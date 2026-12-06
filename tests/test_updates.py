import webbrowser

import pytest

from mediaserver import updates
from mediaserver.config import Config
from mediaserver.controller import BackgroundTasks, ServerController
from mediaserver.ui_api import create_ui_app
from mediaserver.updates import (
    CHECK_EVERY,
    RELEASES_PAGE,
    Release,
    UpdateChecker,
    is_newer,
    newest,
)

TOKEN = "test-token"
BASE = "http://127.0.0.1:5000"
AUTH = {"X-Api-Token": TOKEN}


def windows(version, installer=True, **extra):
    assets = [{"name": f"HomeMediaServer-Setup-{version}.exe",
               "browser_download_url": f"{RELEASES_PAGE}download/v{version}/HomeMediaServer-Setup-{version}.exe"}]
    return {"tag_name": f"v{version}", "html_url": f"{RELEASES_PAGE}tag/v{version}",
            "assets": assets if installer else [], "draft": False, "prerelease": False, **extra}


def android(version):
    return {"tag_name": f"android-v{version}", "html_url": f"{RELEASES_PAGE}tag/android-v{version}",
            "assets": [{"name": f"HomeMediaServer-{version}.apk",
                        "browser_download_url": f"{RELEASES_PAGE}download/android-v{version}/x.apk"}]}


def installer_url(version):
    return f"{RELEASES_PAGE}download/v{version}/HomeMediaServer-Setup-{version}.exe"


# -- picking the newest release ---------------------------------------------

def test_compares_number_by_number():
    assert is_newer("0.10.0", "0.9.0")
    assert is_newer("0.2.1", "0.2")
    assert not is_newer("0.2.0", "0.2")
    assert not is_newer("0.2.0", "0.2.1")
    assert not is_newer("0.3.0-beta", "0.2.0")
    assert not is_newer("", "0.2.0")


def test_picks_the_newest_windows_release_and_ignores_android():
    releases = [android("9.0.0"), windows("0.2.0"), windows("0.10.0"), windows("0.9.1"), android("0.2.0")]
    assert newest(releases) == Release("0.10.0", installer_url("0.10.0"))


def test_skips_drafts_prereleases_and_odd_tags():
    releases = [windows("0.2.1"), windows("0.3.0", draft=True), windows("0.4.0", prerelease=True),
                {"tag_name": "vnext", "html_url": f"{RELEASES_PAGE}tag/vnext"}, "junk"]
    assert newest(releases).version == "0.2.1"
    assert newest([android("1.0.0")]) is None
    assert newest([]) is None


def test_links_only_into_this_repository():
    assert newest([windows("0.3.0", installer=False)]).url == f"{RELEASES_PAGE}tag/v0.3.0"
    elsewhere = windows("0.3.0", html_url="https://example.com/release")
    elsewhere["assets"][0]["browser_download_url"] = "https://example.com/evil.exe"
    assert newest([elsewhere]) is None
    sneaky_installer = windows("0.3.0")
    sneaky_installer["assets"][0]["browser_download_url"] = "https://example.com/evil.exe"
    assert newest([sneaky_installer]).url == f"{RELEASES_PAGE}tag/v0.3.0"


# -- the checker ----------------------------------------------------------------

class Clock:
    def __init__(self):
        self.now = 1_000_000.0

    def __call__(self):
        return self.now


@pytest.fixture
def cfg(tmp_path):
    return Config(tmp_path / "config.json")


@pytest.fixture
def clock():
    return Clock()


def make_checker(cfg, clock, releases, installed="0.2.1"):
    calls = []

    def fetch():
        calls.append(clock())
        if isinstance(releases, Exception):
            raise releases
        return releases

    checker = UpdateChecker(cfg, fetch=fetch, installed=installed, clock=clock)
    checker.calls = calls
    return checker


def test_finds_and_remembers_a_newer_version(cfg, clock, tmp_path):
    checker = make_checker(cfg, clock, [windows("0.2.1"), windows("0.2.2"), android("0.3.0")])
    assert checker.status() == {"available": None, "up_to_date": False, "checking": False, "auto": True}
    checker.check()
    expected = {"version": "0.2.2", "url": installer_url("0.2.2")}
    assert checker.status()["available"] == expected
    # Remembered across restarts, so it shows straight away next time.
    again = UpdateChecker(Config(tmp_path / "config.json"), installed="0.2.1")
    assert again.status()["available"] == expected
    # Once that version is installed, it's no longer offered.
    assert UpdateChecker(cfg, installed="0.2.2").status() == {
        "available": None, "up_to_date": True, "checking": False, "auto": True}


def test_up_to_date_when_nothing_newer(cfg, clock):
    checker = make_checker(cfg, clock, [windows("0.2.1"), android("0.9.0")])
    assert checker.check() == Release("0.2.1", installer_url("0.2.1"))
    assert checker.status()["up_to_date"] is True
    assert checker.status()["available"] is None


def test_checks_at_most_once_a_day_and_only_when_on(cfg, clock):
    checker = make_checker(cfg, clock, [windows("0.2.1")])
    assert checker.due()
    checker.check()
    assert not checker.due()
    clock.now += CHECK_EVERY - 60
    assert not checker.due()
    clock.now += 120
    assert checker.due()
    cfg.update(check_for_updates=False)
    assert not checker.due()
    cfg.update(check_for_updates=True)
    clock.now -= 10 * CHECK_EVERY  # the PC's clock went backwards: check rather than wait for years
    assert checker.due()


def test_failed_check_keeps_what_it_knew(cfg, clock):
    make_checker(cfg, clock, [windows("0.2.2")]).check()
    checker = make_checker(cfg, clock, OSError("offline"))
    with pytest.raises(OSError):
        checker.check()
    assert checker.status()["available"]["version"] == "0.2.2"
    assert checker.checking is False


def test_announces_each_new_version_once(cfg, clock):
    releases = [windows("0.2.2")]
    checker = make_checker(cfg, clock, releases)
    heard = []
    checker.on_new_release(heard.append)
    checker.check()
    checker.check()
    releases.append(windows("0.2.3"))
    checker.check()
    assert [r.version for r in heard] == ["0.2.2", "0.2.3"]


# -- the window's API -----------------------------------------------------------

@pytest.fixture
def opened(monkeypatch):
    urls = []
    monkeypatch.setattr(webbrowser, "open", urls.append)
    return urls


@pytest.fixture
def setup(ctx, clock, monkeypatch, opened):
    from mediaserver import autostart

    monkeypatch.setattr(autostart, "is_enabled", lambda: False)
    releases = [windows("0.2.1")]
    checker = make_checker(ctx.config, clock, releases)
    app = create_ui_app(ctx, ServerController(ctx), BackgroundTasks(ctx), TOKEN, updates=checker)
    app.config["ALLOWED_HOSTS"] = {"127.0.0.1:5000"}
    return app.test_client(), checker, releases


def api(client, method, path, json=None):
    return client.open(path, method=method, json=json, headers=AUTH, base_url=BASE)


def test_status_and_check_now(setup):
    client, _, releases = setup
    assert api(client, "GET", "/api/status").get_json()["update"]["up_to_date"] is False
    data = api(client, "POST", "/api/check-updates").get_json()
    assert data["update"]["up_to_date"] is True
    releases.append(windows("0.2.2"))
    data = api(client, "POST", "/api/check-updates").get_json()
    assert data["update"]["available"]["version"] == "0.2.2"


def test_check_now_reports_github_trouble(setup):
    client, checker, _ = setup
    checker.fetch = lambda: (_ for _ in ()).throw(OSError("offline"))
    r = api(client, "POST", "/api/check-updates")
    assert r.status_code == 400
    assert "Couldn't reach GitHub" in r.get_json()["error"]


def test_download_opens_only_a_newer_release(setup, opened):
    client, checker, releases = setup
    assert api(client, "POST", "/api/open-update").status_code == 400  # nothing newer yet
    releases.append(windows("0.2.2"))
    checker.check()
    assert api(client, "POST", "/api/open-update").status_code == 200
    assert opened == [installer_url("0.2.2")]


def test_turning_checks_off_and_on(setup):
    client, _, _ = setup
    data = api(client, "POST", "/api/settings", {"check_for_updates": False}).get_json()
    assert data["update"]["auto"] is False
    assert api(client, "POST", "/api/settings", {"check_for_updates": "yes"}).status_code == 400
    data = api(client, "POST", "/api/settings", {"check_for_updates": True}).get_json()
    assert data["update"]["auto"] is True


def test_no_checker_means_no_updates(ctx, monkeypatch):
    from mediaserver import autostart

    monkeypatch.setattr(autostart, "is_enabled", lambda: False)
    app = create_ui_app(ctx, ServerController(ctx), BackgroundTasks(ctx), TOKEN)
    app.config["ALLOWED_HOSTS"] = {"127.0.0.1:5000"}
    client = app.test_client()
    assert api(client, "GET", "/api/status").get_json()["update"] is None
    assert api(client, "POST", "/api/check-updates").status_code == 400
    assert api(client, "POST", "/api/open-update").status_code == 400


def test_real_fetch_sends_only_the_request(monkeypatch):
    sent = {}

    class Reply:
        def __enter__(self):
            return self

        def __exit__(self, *exc):
            return False

        def read(self, *args):
            return b"[]"

    def fake_urlopen(request, timeout):
        sent["url"], sent["headers"], sent["data"] = request.full_url, dict(request.header_items()), request.data
        return Reply()

    monkeypatch.setattr(updates.urllib.request, "urlopen", fake_urlopen)
    assert updates.fetch_releases() == []
    assert sent["url"] == updates.RELEASES_API
    assert sent["data"] is None
    assert set(sent["headers"]) == {"Accept", "User-agent"}


def test_source_code_opens_the_repository(setup, opened):
    client, _, _ = setup
    assert api(client, "POST", "/api/open-source").status_code == 200
    assert opened == ["https://github.com/sampathkosireddy/home-media-server"]
