import pytest

from mediaserver import app as app_module
from mediaserver.app import WINDOW_MIN_SIZE, WindowBridge


class FakeWindow:
    """The parts of a pywebview window that fitting uses (logical pixels)."""

    def __init__(self, width=780, height=760, x=100, y=50):
        self.width, self.height, self.x, self.y = width, height, x, y
        self.calls = []

    def resize(self, width, height):
        self.calls.append(("resize", width, height))
        self.width, self.height = width, height

    def move(self, x, y):
        self.calls.append(("move", x, y))
        self.x, self.y = x, y


@pytest.fixture
def bridge(monkeypatch):
    monkeypatch.setattr(app_module, "work_area", lambda window: (0, 0, 1920, 1040))
    b = WindowBridge()
    b.window = FakeWindow()
    return b


def test_fit_grows_the_window_to_the_content(bridge):
    # Window 760 tall with a 720 px page area: 40 px of title bar and borders.
    bridge.fit(content=900, viewport=720)
    assert bridge.window.height == 940
    assert bridge.window.width == 780


def test_fit_shrinks_and_centers_on_first_fit(bridge):
    bridge.fit(content=600, viewport=720, center=True)
    assert bridge.window.height == 640
    assert bridge.window.y == (1040 - 640) // 2


def test_fit_stays_on_screen(bridge):
    bridge.fit(content=2000, viewport=720)
    assert bridge.window.height == 1040
    assert bridge.window.y == 0


def test_fit_keeps_the_minimum_size(bridge):
    bridge.fit(content=100, viewport=720)
    assert bridge.window.height == WINDOW_MIN_SIZE[1]


def test_fit_does_nothing_when_it_already_fits(bridge):
    bridge.fit(content=721, viewport=720)
    assert bridge.window.calls == []


def test_fit_without_a_work_area(monkeypatch):
    monkeypatch.setattr(app_module, "work_area", lambda window: None)
    b = WindowBridge()
    b.window = FakeWindow()
    b.fit(content=900, viewport=720, center=True)
    assert b.window.calls == [("resize", 780, 940)]


def test_first_fit_restores_the_width_after_a_scale_mixup(bridge):
    # Sized for a 100% screen, then placed on a 150% one: 520 logical px wide.
    bridge.window.width = 520
    bridge.fit(content=700, viewport=720, center=True)
    assert bridge.window.width == app_module.WINDOW_SIZE[0]


def test_first_fit_width_stays_on_a_narrow_screen(monkeypatch):
    monkeypatch.setattr(app_module, "work_area", lambda window: (0, 0, 640, 1040))
    b = WindowBridge()
    b.window = FakeWindow()
    b.fit(content=700, viewport=720, center=True)
    assert b.window.width == 640


def test_later_fits_keep_the_width_you_chose(bridge):
    bridge.window.width = 900
    bridge.fit(content=700, viewport=720)
    assert bridge.window.width == 900


@pytest.mark.parametrize("quitting,close_to_tray,sharing,hide", [
    (False, True, True, True),     # sharing: hide to the tray so the TV keeps playing
    (False, True, False, False),   # sharing stopped: nothing to keep running, quit
    (False, False, True, False),   # setting off: quit
    (True, True, True, False),     # Quit from the tray menu
])
def test_hide_on_close(quitting, close_to_tray, sharing, hide):
    assert app_module.hide_on_close(quitting, close_to_tray, sharing) is hide
