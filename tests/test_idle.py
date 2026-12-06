import pytest

from mediaserver import autostart
from mediaserver.config import Config
from mediaserver.controller import AppContext, BackgroundTasks
from mediaserver.idle import IDLE_CHOICES, IdleTimer, IdleWatcher, idle_label
from mediaserver.lan_app import create_lan_app
from mediaserver.ui_api import create_ui_app

TOKEN = "test-token"
BASE = "http://127.0.0.1:5000"


class Clock:
    def __init__(self):
        self.now = 1_000_000.0

    def __call__(self):
        return self.now


class FakeController:
    """Just enough of ServerController: running, start/stop and state listeners."""

    def __init__(self):
        self.running = False
        self.error = self.warning = None
        self._listeners = []

    def on_state_change(self, listener):
        self._listeners.append(listener)

    def start(self):
        self.running = True
        for listener in self._listeners:
            listener()

    def stop(self):
        self.running = False
        for listener in self._listeners:
            listener()


@pytest.fixture
def clock():
    return Clock()


@pytest.fixture
def setup(ctx, clock):
    ctx.activity = IdleTimer(clock)
    controller = FakeController()
    watcher = IdleWatcher(ctx, controller)
    return ctx, controller, watcher


def test_labels_and_choices():
    assert [idle_label(m) for m in IDLE_CHOICES] == ["never", "30 minutes", "1 hour", "2 hours", "4 hours"]


def test_timer(clock):
    timer = IdleTimer(clock)
    assert timer.stops_at(60) == clock.now + 3600
    clock.now += 3599
    assert not timer.expired(60)
    clock.now += 1
    assert timer.expired(60)
    timer.touch()
    assert not timer.expired(60)
    assert timer.stops_at(0) is None and not timer.expired(0)


def test_turns_sharing_off_after_the_chosen_time(setup, clock):
    ctx, controller, watcher = setup
    stopped = []
    watcher.on_idle_stop(stopped.append)
    controller.start()
    ctx.config.update(stop_when_idle_minutes=30)
    assert watcher.status()["stops_at"] == clock.now + 1800
    clock.now += 29 * 60
    assert watcher.check() is False and controller.running
    clock.now += 60
    assert watcher.check() is True
    assert controller.running is False
    assert stopped == [30]
    assert watcher.status() == {"minutes": 30, "stops_at": None, "stopped_after": 30}
    # Turning it back on starts a fresh count and clears the reason.
    controller.start()
    assert watcher.status()["stopped_after"] is None
    assert watcher.check() is False


def test_playing_keeps_sharing_on(setup, clock, media_dir):
    ctx, controller, watcher = setup
    controller.start()
    conn = ctx.streams.open("192.168.1.9", "VLC/3.0", str(media_dir / "Episode 2.mp4"), 100, 0)
    clock.now += 10 * 3600
    assert watcher.check() is False and controller.running
    assert watcher.status()["stops_at"] is None  # nothing to count down while playing
    ctx.streams.close(conn, True)


def test_never_means_never(setup, clock):
    ctx, controller, watcher = setup
    controller.start()
    ctx.config.update(stop_when_idle_minutes=0)
    clock.now += 100 * 3600
    assert watcher.check() is False and controller.running
    assert watcher.status()["stops_at"] is None


def test_changing_the_setting_restarts_the_count(setup, clock):
    ctx, controller, watcher = setup
    controller.start()
    clock.now += 3 * 3600  # idle for 3 hours with "2 hours"... about to stop
    ctx.config.update(stop_when_idle_minutes=60)
    assert watcher.check() is False  # but the change itself counts as activity


def test_only_browsing_and_playing_count_as_activity(ctx, clock, rid):
    ctx.activity = IdleTimer(clock)
    client = create_lan_app(ctx).test_client()
    start = clock.now
    clock.now += 100
    client.get("/dlna/description.xml")
    client.get("/dlna/icon-48.png")
    client.open("/dlna/event/ContentDirectory", method="SUBSCRIBE")
    assert ctx.activity.stops_at(1) == start + 60  # discovery didn't count
    client.post("/dlna/control/ContentDirectory", data=b"<not soap/>")
    assert ctx.activity.stops_at(1) == clock.now + 60
    clock.now += 100
    client.get(f"/media/{rid}/Episode%202.mp4")
    assert ctx.activity.stops_at(1) == clock.now + 60


def test_setting_defaults_and_bad_values(tmp_path):
    cfg = Config(tmp_path / "config.json")
    assert cfg.get().stop_when_idle_minutes == 120
    (tmp_path / "bad.json").write_text('{"stop_when_idle_minutes": 7}', encoding="utf-8")
    assert Config(tmp_path / "bad.json").get().stop_when_idle_minutes == 120


def test_api(setup, monkeypatch):
    ctx, controller, watcher = setup
    monkeypatch.setattr(autostart, "is_enabled", lambda: False)
    app = create_ui_app(ctx, controller, BackgroundTasks(ctx), TOKEN, idle=watcher)
    app.config["ALLOWED_HOSTS"] = {"127.0.0.1:5000"}
    client = app.test_client()

    def post(json):
        return client.post("/api/settings", json=json, headers={"X-Api-Token": TOKEN}, base_url=BASE)

    status = client.get("/api/status", headers={"X-Api-Token": TOKEN}, base_url=BASE).get_json()
    assert status["idle"]["minutes"] == 120
    assert status["settings"]["stop_when_idle_minutes"] == 120
    assert post({"stop_when_idle_minutes": 30}).get_json()["idle"]["minutes"] == 30
    for bad in (7, "30", True, None):
        assert post({"stop_when_idle_minutes": bad}).status_code == 400
    assert AppContext(ctx.config).config.get().stop_when_idle_minutes == 30
