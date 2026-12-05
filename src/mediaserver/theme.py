"""Windows' own look: the user's accent colour and dark title bars."""

from __future__ import annotations

import logging
import sys

log = logging.getLogger(__name__)

ACCENT_KEY = r"Software\Microsoft\Windows\CurrentVersion\Explorer\Accent"
# Windows' default blue, used when the accent colour can't be read (or not on Windows).
DEFAULT_ACCENT = {
    "light": "#005fb8", "dark": "#60cdff",
    "text-light": "#003e92", "text-dark": "#99ebff",
}
DWMWA_USE_IMMERSIVE_DARK_MODE = 20


def palette_from_bytes(data: bytes) -> list[str] | None:
    """Windows' AccentPalette value: 8 RGBA colours, lightest to darkest
    (Light3, Light2, Light1, Accent, Dark1, Dark2, Dark3, unused)."""
    if not isinstance(data, (bytes, bytearray)) or len(data) < 28:
        return None
    return [f"#{data[i]:02x}{data[i + 1]:02x}{data[i + 2]:02x}" for i in range(0, 28, 4)]


def accent_colors() -> dict[str, str]:
    """The accent shades WinUI uses: Dark1 on light backgrounds, Light2 on dark ones."""
    if sys.platform != "win32":
        return dict(DEFAULT_ACCENT)
    import winreg

    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, ACCENT_KEY) as key:
            palette = palette_from_bytes(winreg.QueryValueEx(key, "AccentPalette")[0])
    except OSError:
        palette = None
    if not palette:
        return dict(DEFAULT_ACCENT)
    return {"light": palette[4], "dark": palette[1], "text-light": palette[5], "text-dark": palette[0]}


def accent_css(colors: dict[str, str] | None = None) -> str:
    c = colors or accent_colors()
    return (f":root{{--accent-light:{c['light']};--accent-dark:{c['dark']};"
            f"--accent-text-light:{c['text-light']};--accent-text-dark:{c['text-dark']}}}")


def windows_dark_mode() -> bool:
    if sys.platform != "win32":
        return False
    import winreg

    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER,
                            r"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize") as key:
            return winreg.QueryValueEx(key, "AppsUseLightTheme")[0] == 0
    except OSError:
        return False


def match_title_bar(hwnd: int) -> None:
    """Give the window a dark title bar when Windows apps use dark mode."""
    if sys.platform != "win32":
        return
    import ctypes

    try:
        value = ctypes.c_int(1 if windows_dark_mode() else 0)
        ctypes.windll.dwmapi.DwmSetWindowAttribute(
            ctypes.c_void_p(hwnd), DWMWA_USE_IMMERSIVE_DARK_MODE, ctypes.byref(value), ctypes.sizeof(value))
    except (AttributeError, OSError) as exc:
        log.debug("Couldn't set the title bar theme: %s", exc)
