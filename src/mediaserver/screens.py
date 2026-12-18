"""Keeping the app window on a screen that exists.

Windows moves a visible window off a screen that goes away (a laptop lid closed, a monitor
unplugged or rearranged), but not a hidden or minimized one. The app's window often waits
hidden in the tray, so it could open where a screen used to be, out of sight: its taskbar
button then shows it as open, and each click plays the restore animation towards nothing.

These helpers decide whether a window can be reached and where to put it when it can't.
Rectangles are (left, top, right, bottom) in physical pixels, as Windows reports them.
"""

from __future__ import annotations

Rect = tuple[int, int, int, int]

# A window can be reached if enough of its title bar is on some screen to grab and drag it.
TITLE_BAR = 32
MIN_SHOWING = (64, 16)   # width and height of the title bar that must be on a screen
MINIMIZED = -32000       # where Windows parks a minimized window


def parked(window: Rect) -> bool:
    """Whether this is where Windows keeps a minimized window, which is off screen on purpose."""
    return window[0] <= MINIMIZED or window[1] <= MINIMIZED


def reachable(window: Rect, work_areas: list[Rect]) -> bool:
    """Whether enough of the window's title bar is inside one of the screens' work areas."""
    left, top, right, _ = window
    for a_left, a_top, a_right, a_bottom in work_areas:
        width = min(right, a_right) - max(left, a_left)
        height = min(top + TITLE_BAR, a_bottom) - max(top, a_top)
        if width >= MIN_SHOWING[0] and height >= MIN_SHOWING[1]:
            return True
    return False


def placed(window: Rect, area: Rect, scale: float = 1.0) -> Rect:
    """The window moved to the middle of `area`, and made smaller if it doesn't fit.

    `scale` is the target screen's scale over the window's current one (1.5 when it goes
    from a 100% screen to a 150% one). Windows resizes the window by that much once it
    arrives, so the size returned is in the window's current scale and the position is
    where its top-left corner must be for the resized window to sit in the middle.
    """
    width, height = window[2] - window[0], window[3] - window[1]
    area_width, area_height = area[2] - area[0], area[3] - area[1]
    final_width = min(round(width * scale), area_width)
    final_height = min(round(height * scale), area_height)
    left = area[0] + (area_width - final_width) // 2
    top = area[1] + (area_height - final_height) // 2
    return left, top, left + round(final_width / scale), top + round(final_height / scale)
