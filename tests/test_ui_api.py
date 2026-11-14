import pytest

from mediaserver import autostart
from mediaserver.controller import BackgroundTasks, ServerController
from mediaserver.ui_api import create_ui_app

TOKEN = "test-token"
BASE = "http://127.0.0.1:5000"
AUTH = {"X-Api-Token": TOKEN}


@pytest.fixture
def startup_calls(monkeypatch):
    calls = []
    monkeypatch.setattr(autostart, "is_enabled", lambda: bool(calls and calls[-1]))
    monkeypatch.setattr(autostart, "set_enabled", calls.append)
    return calls


@pytest.fixture
def ui(ctx, startup_calls):
    app = create_ui_app(ctx, ServerController(ctx), BackgroundTasks(ctx), TOKEN)
    app.config["ALLOWED_HOSTS"] = {"127.0.0.1:5000"}
    return app.test_client()


def api(ui, method, path, json=None, headers=AUTH):
    return ui.open(path, method=method, json=json, headers=headers, base_url=BASE)


def test_rejects_other_hosts(ui):
    r = ui.get("/api/status", headers=AUTH, base_url="http://attacker.example:5000")
    assert r.status_code == 403
    assert ui.get("/", base_url="http://attacker.example:5000").status_code == 403


def test_rejects_missing_or_wrong_token(ui):
    assert api(ui, "GET", "/api/status", headers={}).status_code == 403
    assert api(ui, "GET", "/api/status", headers={"X-Api-Token": "nope"}).status_code == 403


def test_page_carries_the_token(ui):
    r = ui.get("/", base_url=BASE)
    assert r.status_code == 200 and TOKEN.encode() in r.data
    assert ui.get("/static/app.js", base_url=BASE).status_code == 200


def test_status(ui, media_dir):
    data = api(ui, "GET", "/api/status").get_json()
    assert data["running"] is False
    assert data["name"] == "Test laptop"
    assert [f["path"] for f in data["folders"]] == [str(media_dir)]
    assert data["streams"] == []


def test_add_and_remove_folders(ui, tmp_path, media_dir):
    music = tmp_path / "Music"
    music.mkdir()
    r = api(ui, "POST", "/api/folders", {"path": f'"{music}"'})  # pasted with quotes
    assert r.status_code == 200
    assert len(r.get_json()["folders"]) == 2

    r = api(ui, "POST", "/api/folders", {"path": str(music)})
    assert r.status_code == 400 and "already shared" in r.get_json()["error"]
    r = api(ui, "POST", "/api/folders", {"path": str(tmp_path / "nope")})
    assert r.status_code == 400 and "doesn't exist" in r.get_json()["error"]
    r = api(ui, "POST", "/api/folders", {"path": ""})
    assert r.status_code == 400

    r = api(ui, "DELETE", "/api/folders", {"path": str(music)})
    assert [f["path"] for f in r.get_json()["folders"]] == [str(media_dir)]


def test_settings(ui, config, startup_calls):
    r = api(ui, "POST", "/api/settings", {"friendly_name": "  Living room laptop ", "keep_awake": False,
                                           "start_with_windows": True})
    assert r.status_code == 200
    s = config.get()
    assert (s.friendly_name, s.keep_awake) == ("Living room laptop", False)
    assert startup_calls == [True]
    assert r.get_json()["settings"]["start_with_windows"] is True


@pytest.mark.parametrize("payload", [
    {"friendly_name": ""},
    {"friendly_name": "x" * 61},
    {"keep_awake": "yes"},
    {"start_with_windows": 1},
])
def test_settings_validation(ui, payload):
    assert api(ui, "POST", "/api/settings", payload).status_code == 400


def test_non_json_body_is_rejected(ui):
    r = ui.post("/api/settings", data="friendly_name=x", headers=AUTH, base_url=BASE)
    assert r.status_code == 400


def test_folder_picker_needs_the_window(ui):
    assert api(ui, "POST", "/api/pick-folder").status_code == 501


def test_open_folder_only_for_shared_folders(ui, tmp_path):
    r = api(ui, "POST", "/api/open-folder", {"path": str(tmp_path)})
    assert r.status_code == 400


class FitRecorder:
    def __init__(self):
        self.fits = []

    def fit(self, content, viewport, center=False):
        self.fits.append((content, viewport, center))


def test_fit_window(ctx, startup_calls):
    window = FitRecorder()
    app = create_ui_app(ctx, ServerController(ctx), BackgroundTasks(ctx), TOKEN, window=window)
    app.config["ALLOWED_HOSTS"] = {"127.0.0.1:5000"}
    client = app.test_client()
    r = api(client, "POST", "/api/fit-window", {"content": 701, "viewport": 650, "center": True})
    assert r.status_code == 200
    assert window.fits == [(701, 650, True)]
    assert api(client, "POST", "/api/fit-window", {"content": "tall"}).status_code == 400


def test_fit_window_without_a_window(ui):
    assert api(ui, "POST", "/api/fit-window", {"content": 700, "viewport": 650}).status_code == 200
