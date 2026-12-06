"""Starts and stops sharing, and runs the background jobs the UI relies on."""

from __future__ import annotations

import errno
import logging
import socket
import threading
import time
from typing import Callable

from cheroot import errors as cheroot_errors
from cheroot import wsgi

from . import APP_ID
from .config import Config
from .dlna.ssdp import SSDPServer
from .httpserver import make_server
from .idle import IdleTimer
from .lan_app import create_lan_app
from .library import Library, count_media_files
from .netinfo import network_status
from .power import set_keep_awake
from .streams import StreamRegistry

log = logging.getLogger(__name__)

# When stopping we close busy sockets ourselves (see _abort_active_connections);
# cheroot then tries to shut them down again and gets "not a socket". That's expected.
cheroot_errors.acceptable_sock_shutdown_error_codes.add(errno.ENOTSOCK)

# How long a stalled send may wait. A paused player stops reading, so this is
# effectively "how long you can pause before the connection is dropped". Players
# reconnect with a Range request when that happens, but a long pause shouldn't
# need it. cheroot's default is 10 s.
LAN_SOCKET_TIMEOUT = 300


class AppContext:
    """Shared state: settings, the current folder library, and active streams."""

    def __init__(self, config: Config):
        self.config = config
        self.streams = StreamRegistry()
        self.activity = IdleTimer()  # touched when someone browses or plays
        self.update_id = 1
        settings = config.get()
        self.library = Library(settings.folders, title=settings.friendly_name)
        config.on_change(self._on_settings_changed)

    def _on_settings_changed(self, changed: set[str]) -> None:
        if changed & {"folders", "friendly_name"}:
            settings = self.config.get()
            self.library = Library(settings.folders, title=settings.friendly_name)
            self.update_id += 1


class ServerController:
    """The LAN media server (HTTP) plus SSDP discovery, started and stopped together."""

    def __init__(self, ctx: AppContext):
        self.ctx = ctx
        self.running = False
        self.error: str | None = None
        self.warning: str | None = None
        self._lock = threading.RLock()
        self._http: wsgi.Server | None = None
        self._http_thread: threading.Thread | None = None
        self._ssdp: SSDPServer | None = None
        self._listeners: list[Callable[[], None]] = []
        ctx.config.on_change(self._on_settings_changed)

    def on_state_change(self, listener: Callable[[], None]) -> None:
        self._listeners.append(listener)

    def start(self) -> None:
        with self._lock:
            if self.running:
                return
            settings = self.ctx.config.get()
            self.error = self.warning = None
            server = make_server(("0.0.0.0", settings.media_port), create_lan_app(self.ctx),
                                 numthreads=24, server_name=APP_ID,
                                 timeout=LAN_SOCKET_TIMEOUT, streaming=True)
            try:
                server.prepare()
            except OSError as exc:
                self.error = (f"Couldn't use port {settings.media_port}. Another app may be "
                              f"using it. ({exc})")
                log.error(self.error)
                self._notify()
                return
            thread = threading.Thread(target=server.serve, name="http-lan", daemon=True)
            thread.start()
            ssdp: SSDPServer | None = SSDPServer(settings.device_uuid, settings.media_port)
            try:
                ssdp.start()
            except OSError as exc:
                self.warning = ("Network discovery couldn't start, so your TV won't find this "
                                f"laptop on its own. ({exc})")
                log.error(self.warning)
                ssdp = None
            self._http, self._http_thread, self._ssdp = server, thread, ssdp
            self.running = True
            log.info("Sharing on port %d", settings.media_port)
        self._notify()

    def stop(self) -> None:
        with self._lock:
            if not self.running:
                return
            if self._ssdp is not None:
                self._ssdp.stop()
            if self._http is not None:
                _stop_http(self._http)
            if self._http_thread is not None:
                self._http_thread.join(timeout=5)
            self._http = self._http_thread = self._ssdp = None
            self.running = False
            self.warning = None
            log.info("Sharing stopped")
        self._notify()

    def _on_settings_changed(self, changed: set[str]) -> None:
        if "media_port" in changed and self.running:
            self.stop()
            self.start()
        elif "friendly_name" in changed and self._ssdp is not None:
            threading.Thread(target=self._ssdp.reannounce, daemon=True).start()

    def _notify(self) -> None:
        for listener in list(self._listeners):
            try:
                listener()
            except Exception:  # noqa: BLE001
                log.exception("State listener failed")


def _abort_active_connections(workers: list) -> None:
    """Close every busy worker's socket.

    cheroot's stop() waits for busy workers and then only shuts the *read* side
    of their sockets. That doesn't interrupt a worker in the middle of sending
    a film, or one blocked because a paused TV stopped reading, so stop() could
    hang until cheroot's 10 s socket timeout (or the end of the film). On
    Windows only closing the socket cancels a thread already waiting to send.
    """
    for worker in workers:
        sock = getattr(getattr(worker, "conn", None), "socket", None)
        if sock is None:
            continue
        for action in (lambda: sock.shutdown(socket.SHUT_RDWR), sock.close):
            try:
                action()
            except OSError:
                pass


def _stop_http(server: wsgi.Server, grace: float = 0.5, timeout: float = 10.0) -> None:
    # Snapshot the workers first: cheroot's ThreadPool.stop() empties its list right away.
    workers = list(getattr(getattr(server, "requests", None), "_threads", None) or ())
    stopper = threading.Thread(target=server.stop, name="http-stop", daemon=True)
    stopper.start()
    stopper.join(grace)  # let short requests (Browse, artwork) finish normally
    deadline = time.monotonic() + timeout
    while stopper.is_alive() and time.monotonic() < deadline:
        _abort_active_connections(workers)
        stopper.join(0.2)
    if stopper.is_alive():
        log.warning("Media server took more than %.0f s to stop", timeout)


class BackgroundTasks:
    """Keep-awake while streaming, network profile checks, and folder file counts."""

    NETWORK_INTERVAL = 30
    RECOUNT_INTERVAL = 600

    def __init__(self, ctx: AppContext):
        self.ctx = ctx
        self.network: dict = {}
        self.file_counts: dict[str, int | None] = {}
        self.keeping_awake = False
        self._stop = threading.Event()
        self._recount = threading.Event()
        self._network_now = threading.Event()
        self._threads: list[threading.Thread] = []
        ctx.config.on_change(self._on_settings_changed)

    def start(self) -> None:
        self._recount.set()
        self._network_now.set()
        for target, name in ((self._power_loop, "keep-awake"), (self._network_loop, "network"),
                             (self._count_loop, "file-count")):
            t = threading.Thread(target=target, name=name, daemon=True)
            t.start()
            self._threads.append(t)

    def stop(self) -> None:
        self._stop.set()
        self._recount.set()
        self._network_now.set()
        for t in self._threads:
            t.join(timeout=3)

    def refresh_network(self) -> None:
        self._network_now.set()

    def _on_settings_changed(self, changed: set[str]) -> None:
        if "folders" in changed:
            self._recount.set()

    def _power_loop(self) -> None:
        # SetThreadExecutionState belongs to the calling thread, so only this thread touches it.
        awake = False
        while not self._stop.wait(3):
            want = self.ctx.config.get().keep_awake and self.ctx.streams.any_active()
            if want != awake:
                set_keep_awake(want)
                awake = self.keeping_awake = want
                log.info("Keep-awake %s", "on" if want else "off")
        if awake:
            set_keep_awake(False)
            self.keeping_awake = False

    def _network_loop(self) -> None:
        while not self._stop.is_set():
            self._network_now.wait(self.NETWORK_INTERVAL)
            self._network_now.clear()
            if self._stop.is_set():
                break
            try:
                self.network = network_status()
            except Exception:  # noqa: BLE001
                log.exception("Network check failed")

    def _count_loop(self) -> None:
        while not self._stop.is_set():
            self._recount.wait(self.RECOUNT_INTERVAL)
            self._recount.clear()
            if self._stop.is_set():
                break
            folders = self.ctx.config.get().folders
            counts = {f: self.file_counts.get(f) for f in folders}
            self.file_counts = dict(counts)
            for folder in folders:
                if self._stop.is_set() or self._recount.is_set():
                    break
                counts[folder] = count_media_files(folder, self._stop)
                self.file_counts = dict(counts)
