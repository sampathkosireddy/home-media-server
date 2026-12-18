"""Entry point: starts sharing, the local UI server, the app window and the tray icon."""

from __future__ import annotations

import argparse
import json
import logging
import logging.handlers
import secrets
import sys
import threading
import time
import urllib.request
import webbrowser

from . import APP_ID, APP_NAME, __version__
from .config import Config, app_data_dir
from .controller import AppContext, BackgroundTasks, ServerController
from .httpserver import make_server
from .idle import IdleWatcher, idle_label
from .screens import parked, placed, reachable
from .theme import match_title_bar, windows_dark_mode
from .ui_api import create_ui_app
from .updates import Release, UpdateChecker

log = logging.getLogger("mediaserver")

INSTANCE_FILE = "instance.json"
# The window opens at this size, then the page fits its height to the content.
WINDOW_SIZE = (780, 760)
WINDOW_MIN_SIZE = (560, 480)


def setup_logging(verbose: bool) -> None:
    handlers: list[logging.Handler] = [logging.handlers.RotatingFileHandler(
        app_data_dir() / "server.log", maxBytes=1_000_000, backupCount=2, encoding="utf-8")]
    if sys.stderr is not None:  # pythonw has no console
        handlers.append(logging.StreamHandler())
    logging.basicConfig(level=logging.DEBUG if verbose else logging.INFO,
                        format="%(asctime)s %(levelname)s %(name)s: %(message)s",
                        handlers=handlers, force=True)
    for noisy in ("cheroot", "werkzeug", "PIL", "pywebview"):
        logging.getLogger(noisy).setLevel(logging.WARNING)


# -- single instance ---------------------------------------------------------

def signal_existing_instance() -> bool:
    """If the app is already running, ask it to show its window and return True."""
    try:
        info = json.loads((app_data_dir() / INSTANCE_FILE).read_text(encoding="utf-8"))
        req = urllib.request.Request(
            f"http://127.0.0.1:{int(info['port'])}/api/show", data=b"", method="POST",
            headers={"X-Api-Token": info["token"], "Content-Type": "application/json"})
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        with opener.open(req, timeout=2) as resp:
            return resp.status == 200
    except (OSError, ValueError, KeyError, TypeError):
        return False


def write_instance_file(port: int, token: str) -> None:
    (app_data_dir() / INSTANCE_FILE).write_text(json.dumps({"port": port, "token": token}),
                                                encoding="utf-8")


def remove_instance_file() -> None:
    try:
        (app_data_dir() / INSTANCE_FILE).unlink()
    except OSError:
        pass


# -- pieces ------------------------------------------------------------------

class UiServer:
    """Serves the app window's page and API on 127.0.0.1 at a random free port."""

    def __init__(self, app):
        self._server = make_server(("127.0.0.1", 0), app, numthreads=8,
                                   server_name=f"{APP_ID}-ui")
        self._thread: threading.Thread | None = None

    def start(self) -> int:
        self._server.prepare()
        self._thread = threading.Thread(target=self._server.serve, name="http-ui", daemon=True)
        self._thread.start()
        return self._server.bind_addr[1]

    def stop(self) -> None:
        self._server.stop()
        if self._thread is not None:
            self._thread.join(timeout=3)


class WindowBridge:
    """What the UI API needs from the native window."""

    def __init__(self):
        self.window = None
        self._watcher = None

    def watch_screens(self) -> None:
        """Hook the native window's messages once it exists (see ScreenWatcher)."""
        if self._watcher is not None or self.window is None or sys.platform != "win32":
            return
        try:
            hwnd = self.window.native.Handle.ToInt64()
            match_title_bar(hwnd)
            self._watcher = ScreenWatcher(hwnd)
        except Exception:  # noqa: BLE001 - only matters with several screens
            log.debug("Couldn't watch the window's screens", exc_info=True)

    def pick_folder(self) -> str | None:
        import webview

        result = self.window.create_file_dialog(webview.FileDialog.FOLDER)
        if not result:
            return None
        return result[0] if isinstance(result, (list, tuple)) else str(result)

    def show(self) -> None:
        if self.window is not None:
            self.watch_screens()  # before showing, so the window can't open off screen
            self.window.show()
            self.window.restore()

    def fit(self, content: int, viewport: int, center: bool = False) -> None:
        """Make the page area `content` tall, within the screen's free area.

        pywebview sizes are the whole window in logical pixels, the same units as
        the page's CSS pixels, so the title bar and borders are height - viewport.
        """
        w = self.window
        if w is None or viewport <= 0 or content <= 0:
            return
        self.watch_screens()
        current_width, height = w.width, w.height
        width = current_width
        target = max(WINDOW_MIN_SIZE[1], content + height - viewport)
        area = work_area(w)
        if center:
            # First fit: also restore the intended width, in case the window was
            # sized for one screen's scale and then placed on another.
            width = WINDOW_SIZE[0] if area is None else min(WINDOW_SIZE[0], area[2])
        if area is not None:
            target = min(target, area[3])
        if abs(target - height) > 2 or width != current_width:
            w.resize(width, target)
            log.debug("Window fitted to its content: %dx%d", width, target)
        if area is not None:
            top, free = area[1], area[3]
            y = w.y
            if center or y < top or y + target > top + free:
                w.move(w.x, top + max(0, (free - target) // 2))


def work_area(window) -> tuple[int, int, int, int] | None:
    """(left, top, width, height) of the free area (no taskbar) of the monitor the
    window is on, in pywebview's logical pixels. None if unknown."""
    if sys.platform != "win32":
        return None
    import ctypes
    from ctypes import wintypes

    class MonitorInfo(ctypes.Structure):
        _fields_ = [("cbSize", wintypes.DWORD), ("rcMonitor", wintypes.RECT),
                    ("rcWork", wintypes.RECT), ("dwFlags", wintypes.DWORD)]

    try:
        native = window.native
        hwnd, scale = native.Handle.ToInt64(), native._scale  # noqa: SLF001
        user32 = ctypes.windll.user32
        user32.MonitorFromWindow.restype = ctypes.c_void_p
        user32.MonitorFromWindow.argtypes = [ctypes.c_void_p, wintypes.DWORD]
        monitor = user32.MonitorFromWindow(hwnd, 2)  # MONITOR_DEFAULTTONEAREST
        info = MonitorInfo(cbSize=ctypes.sizeof(MonitorInfo))
        if not monitor or not user32.GetMonitorInfoW(ctypes.c_void_p(monitor), ctypes.byref(info)):
            return None
        r = info.rcWork
        return (round(r.left / scale), round(r.top / scale),
                round((r.right - r.left) / scale), round((r.bottom - r.top) / scale))
    except Exception:  # noqa: BLE001 - sizing is best effort
        log.debug("Couldn't read the screen's work area", exc_info=True)
        return None


class Tray:
    def __init__(self, controller: ServerController, updates: UpdateChecker, idle: IdleWatcher,
                 on_open, on_quit):
        import pystray

        from .icon import tray_icon

        def toggle():
            threading.Thread(
                target=controller.stop if controller.running else controller.start,
                daemon=True).start()

        def download():
            release = updates.available
            if release is not None:
                webbrowser.open(release.url)

        def download_label(item) -> str:
            release = updates.available
            return f"Download version {release.version}" if release else "Download update"

        menu = pystray.Menu(
            pystray.MenuItem(f"Open {APP_NAME}", lambda: on_open(), default=True),
            pystray.MenuItem(
                lambda item: "Stop sharing" if controller.running else "Start sharing", toggle),
            pystray.MenuItem(download_label, download, visible=lambda item: updates.available is not None),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem("Quit", lambda: on_quit()),
        )
        self.icon = pystray.Icon(APP_ID, tray_icon(), APP_NAME, menu)
        controller.on_state_change(self.refresh)
        updates.on_new_release(self._announce)
        idle.on_idle_stop(lambda minutes: self.notify(
            f"Stopped sharing: nothing played for {idle_label(minutes)}."))

    def _announce(self, release: Release) -> None:
        self.refresh()
        self.notify(f"Version {release.version} is available. Open {APP_NAME} to download it.")

    def start(self) -> None:
        threading.Thread(target=self.icon.run, name="tray", daemon=True).start()

    def refresh(self) -> None:
        try:
            self.icon.update_menu()
        except Exception:  # noqa: BLE001 - tray may not be up yet
            pass

    def notify(self, message: str) -> None:
        try:
            self.icon.notify(message, APP_NAME)
        except Exception:  # noqa: BLE001
            log.debug("Tray notification failed", exc_info=True)

    def stop(self) -> None:
        try:
            self.icon.stop()
        except Exception:  # noqa: BLE001
            pass


def enable_sharp_scaling() -> bool:
    """Draw the window at each screen's own scale (e.g. 150%) instead of letting
    Windows stretch a 100% window, which looks blurry.

    Must run before any window exists. pywebview later asks for the older
    "system DPI" mode, which Windows ignores once this is set.
    """
    if sys.platform != "win32":
        return False
    import ctypes

    try:
        per_monitor_v2 = ctypes.c_void_p(-4)  # DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2
        if ctypes.windll.user32.SetProcessDpiAwarenessContext(per_monitor_v2):
            return True
    except (AttributeError, OSError):
        pass
    try:  # Windows 8.1 / early Windows 10
        return ctypes.windll.shcore.SetProcessDpiAwareness(2) == 0  # PER_MONITOR_DPI_AWARE
    except (AttributeError, OSError):
        return False


class ScreenWatcher:
    """Hooks the window's message handler to keep the window on the screens.

    - Moving to a screen with a different scale (say from 100% to 150%): Windows sends the
      window its new size in WM_DPICHANGED, but the WinForms form pywebview uses only acts
      on it when .NET's own DPI setting is on, which needs an app.config. This applies it.
    - Appearing where no screen is: Windows doesn't move a hidden or minimized window off a
      screen that goes away, so showing or restoring it later can put it out of sight. Every
      move passes through WM_WINDOWPOSCHANGING first, so this checks the destination there
      and moves it to the middle of the screen the mouse is on (see screens.py).
    """

    WM_WINDOWPOSCHANGING = 0x0046
    WM_DPICHANGED = 0x02E0
    GWLP_WNDPROC = -4
    SWP_NOSIZE, SWP_NOMOVE, SWP_SHOWWINDOW, SWP_HIDEWINDOW = 0x0001, 0x0002, 0x0040, 0x0080

    def __init__(self, hwnd: int):
        import ctypes
        from ctypes import wintypes

        class WindowPos(ctypes.Structure):
            _fields_ = [("hwnd", wintypes.HWND), ("insert_after", wintypes.HWND), ("x", ctypes.c_int),
                        ("y", ctypes.c_int), ("cx", ctypes.c_int), ("cy", ctypes.c_int),
                        ("flags", wintypes.UINT)]

        class MonitorInfo(ctypes.Structure):
            _fields_ = [("cbSize", wintypes.DWORD), ("rcMonitor", wintypes.RECT),
                        ("rcWork", wintypes.RECT), ("dwFlags", wintypes.DWORD)]

        self._ctypes, self._wintypes = ctypes, wintypes
        self._monitor_info = MonitorInfo
        self._user32 = user32 = ctypes.windll.user32
        self._rect_ptr = ctypes.POINTER(wintypes.RECT)
        self._pos_ptr = ctypes.POINTER(WindowPos)
        self._cast = ctypes.cast
        proc_type = ctypes.WINFUNCTYPE(wintypes.LPARAM, wintypes.HWND, wintypes.UINT,
                                       wintypes.WPARAM, wintypes.LPARAM)
        self._enum_type = ctypes.WINFUNCTYPE(wintypes.BOOL, ctypes.c_void_p, ctypes.c_void_p,
                                             ctypes.POINTER(wintypes.RECT), wintypes.LPARAM)
        user32.SetWindowLongPtrW.restype = ctypes.c_void_p
        user32.SetWindowLongPtrW.argtypes = [wintypes.HWND, ctypes.c_int, ctypes.c_void_p]
        user32.CallWindowProcW.restype = wintypes.LPARAM
        user32.CallWindowProcW.argtypes = [ctypes.c_void_p, wintypes.HWND, wintypes.UINT,
                                           wintypes.WPARAM, wintypes.LPARAM]
        user32.EnumDisplayMonitors.argtypes = [ctypes.c_void_p, ctypes.c_void_p, self._enum_type,
                                               wintypes.LPARAM]
        user32.MonitorFromPoint.restype = ctypes.c_void_p
        user32.MonitorFromPoint.argtypes = [wintypes.POINT, wintypes.DWORD]
        user32.GetMonitorInfoW.argtypes = [ctypes.c_void_p, ctypes.c_void_p]
        user32.GetDpiForWindow.argtypes = [wintypes.HWND]
        self._proc = proc_type(self._handle)  # keep a reference: Windows calls it
        self._previous = user32.SetWindowLongPtrW(hwnd, self.GWLP_WNDPROC,
                                                  ctypes.cast(self._proc, ctypes.c_void_p))
        if not self._previous:
            raise OSError("Couldn't hook the window's messages")

    def _handle(self, hwnd, msg, wparam, lparam):
        if msg == self.WM_WINDOWPOSCHANGING:
            try:
                self._keep_on_screen(hwnd, lparam)
            except Exception:  # noqa: BLE001 - never break the window's message loop
                pass
        result = self._user32.CallWindowProcW(self._previous, hwnd, msg, wparam, lparam)
        if msg == self.WM_DPICHANGED:
            try:
                r = self._cast(lparam, self._rect_ptr).contents
                self._user32.SetWindowPos(hwnd, None, r.left, r.top, r.right - r.left,
                                          r.bottom - r.top, 0x0004 | 0x0010)  # NOZORDER|NOACTIVATE
            except Exception:  # noqa: BLE001 - never break the window's message loop
                pass
        return result

    def _keep_on_screen(self, hwnd, lparam) -> None:
        user32 = self._user32
        pos = self._cast(lparam, self._pos_ptr).contents
        flags = pos.flags
        if flags & self.SWP_HIDEWINDOW or not (flags & self.SWP_SHOWWINDOW or user32.IsWindowVisible(hwnd)):
            return  # nobody sees where a hidden window is
        left, top, width, height = pos.x, pos.y, pos.cx, pos.cy
        if flags & (self.SWP_NOMOVE | self.SWP_NOSIZE):
            current = self._wintypes.RECT()
            user32.GetWindowRect(hwnd, self._ctypes.byref(current))
            if flags & self.SWP_NOMOVE:
                left, top = current.left, current.top
            if flags & self.SWP_NOSIZE:
                width, height = current.right - current.left, current.bottom - current.top
        window = (left, top, left + width, top + height)
        if width <= 0 or height <= 0 or parked(window) or reachable(window, self._work_areas()):
            return
        area, screen_dpi = self._screen_under_mouse()
        window_dpi = user32.GetDpiForWindow(hwnd) or 96
        moved = placed(window, area, screen_dpi / window_dpi)
        pos.x, pos.y = moved[0], moved[1]
        pos.cx, pos.cy = moved[2] - moved[0], moved[3] - moved[1]
        pos.flags = flags & ~(self.SWP_NOMOVE | self.SWP_NOSIZE)
        log.info("Window would have been off every screen at %s; moved it to %s", window, moved)

    def _work_areas(self) -> list[tuple[int, int, int, int]]:
        areas = []

        def add(monitor, _dc, _rect, _data):
            info = self._monitor_info(cbSize=self._ctypes.sizeof(self._monitor_info))
            if self._user32.GetMonitorInfoW(monitor, self._ctypes.byref(info)):
                r = info.rcWork
                areas.append((r.left, r.top, r.right, r.bottom))
            return True

        self._user32.EnumDisplayMonitors(None, None, self._enum_type(add), 0)
        return areas

    def _screen_under_mouse(self) -> tuple[tuple[int, int, int, int], int]:
        """The work area and scale (in DPI) of the screen the mouse is on, else the main one."""
        ctypes, user32 = self._ctypes, self._user32
        point = self._wintypes.POINT()
        user32.GetCursorPos(ctypes.byref(point))
        monitor = user32.MonitorFromPoint(point, 1)  # MONITOR_DEFAULTTOPRIMARY
        info = self._monitor_info(cbSize=ctypes.sizeof(self._monitor_info))
        user32.GetMonitorInfoW(monitor, ctypes.byref(info))
        dpi_x, dpi_y = ctypes.c_uint(96), ctypes.c_uint(96)
        try:
            ctypes.windll.shcore.GetDpiForMonitor(ctypes.c_void_p(monitor), 0, ctypes.byref(dpi_x),
                                                  ctypes.byref(dpi_y))  # MDT_EFFECTIVE_DPI
        except (AttributeError, OSError):
            pass
        r = info.rcWork
        return (r.left, r.top, r.right, r.bottom), dpi_x.value or 96


# -- run modes ---------------------------------------------------------------

def hide_on_close(quitting: bool, close_to_tray: bool, sharing: bool) -> bool:
    """Closing the window hides it to the tray only while sharing, so the TV can
    keep playing. With sharing stopped there's nothing to keep running: quit."""
    return not quitting and close_to_tray and sharing


def run_gui(ui_url: str, minimized: bool, ctx: AppContext, controller: ServerController,
            bridge: WindowBridge, updates: UpdateChecker, idle: IdleWatcher) -> None:
    import webview

    enable_sharp_scaling()
    quitting = threading.Event()
    told_about_tray = threading.Event()
    window = webview.create_window(
        APP_NAME, ui_url, width=WINDOW_SIZE[0], height=WINDOW_SIZE[1], min_size=WINDOW_MIN_SIZE,
        hidden=minimized,
        background_color="#202020" if windows_dark_mode() else "#F3F3F3")  # matches the page
    bridge.window = window
    # As soon as the window exists, before it is first shown (even when it starts hidden).
    window.events.before_show += bridge.watch_screens

    def quit_app():
        quitting.set()
        window.destroy()

    tray = Tray(controller, updates, idle, on_open=bridge.show, on_quit=quit_app)

    def on_closing():
        if not hide_on_close(quitting.is_set(), ctx.config.get().close_to_tray,
                             controller.running):
            quitting.set()
            return True
        threading.Thread(target=window.hide, daemon=True).start()
        if not told_about_tray.is_set():
            told_about_tray.set()
            tray.notify("Still running in the tray, so your TV can keep playing.")
        return False

    window.events.closing += on_closing
    tray.start()
    webview.start(private_mode=True)  # blocks until the window is destroyed
    tray.stop()


def run_headless(ui_url: str) -> None:
    print(f"{APP_NAME} {__version__} running. Settings page: {ui_url}", flush=True)
    print("Press Ctrl+C to stop.", flush=True)
    try:
        while True:
            time.sleep(1)  # time.sleep, unlike Event.wait, wakes up for Ctrl+C on Windows
    except KeyboardInterrupt:
        pass


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="home-media-server", description=APP_NAME)
    parser.add_argument("--headless", action="store_true",
                        help="no window or tray icon; open the printed settings page in a browser")
    parser.add_argument("--minimized", action="store_true", help="start hidden in the tray")
    parser.add_argument("--verbose", action="store_true", help="debug logging")
    args = parser.parse_args(argv)
    setup_logging(args.verbose)

    if signal_existing_instance():
        log.info("Already running; asked the existing window to show itself")
        return 0

    ctx = AppContext(Config())
    controller = ServerController(ctx)
    tasks = BackgroundTasks(ctx)
    tasks.start()
    updates = UpdateChecker(ctx.config)
    updates.start()
    idle = IdleWatcher(ctx, controller)
    idle.start()

    token = secrets.token_urlsafe(24)
    bridge = None if args.headless else WindowBridge()
    ui_app = create_ui_app(ctx, controller, tasks, token, bridge, updates, idle)
    ui = UiServer(ui_app)
    port = ui.start()
    ui_app.config["ALLOWED_HOSTS"] = {f"127.0.0.1:{port}", f"localhost:{port}"}
    ui_url = f"http://127.0.0.1:{port}/"
    write_instance_file(port, token)
    log.info("%s %s starting; UI at %s", APP_NAME, __version__, ui_url)

    controller.start()
    try:
        if args.headless:
            run_headless(ui_url)
        else:
            run_gui(ui_url, args.minimized, ctx, controller, bridge, updates, idle)
    finally:
        log.info("Shutting down")
        controller.stop()
        tasks.stop()
        updates.stop()
        idle.stop()
        ui.stop()
        remove_instance_file()
    return 0
