"""Tracks what's being streamed, for the "Streaming now" panel and keep-awake."""

from __future__ import annotations

import itertools
import logging
import os
import socket
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field

log = logging.getLogger(__name__)

# A paused player may close its connection; keep showing the stream briefly.
LINGER_SECONDS = 10.0
FORGET_SECONDS = 120.0
# Streams smaller and shorter than this aren't logged when they end.
LOG_MIN_BYTES = 4_000_000
LOG_MIN_SECONDS = 5.0


@dataclass
class Connection:
    id: int
    client_ip: str
    user_agent: str
    path: str
    size: int
    position: int
    sent: int = 0
    open: bool = True
    opened_at: float = field(default_factory=time.monotonic)
    last_activity: float = field(default_factory=time.monotonic)


def guess_player(user_agent: str) -> str:
    ua = user_agent.lower()
    for needle, name in (("vlc", "VLC"), ("kodi", "Kodi"), ("nova", "Nova"),
                         ("archos", "Nova"), ("exoplayer", "ExoPlayer"), ("mxplayer", "MX Player")):
        if needle in ua:
            return name
    return user_agent.split(" ", 1)[0][:40] if user_agent else "Unknown player"


class DeviceNames:
    """Best-effort reverse-DNS names for client IPs, looked up in the background."""

    def __init__(self):
        self._names: dict[str, str | None] = {}
        self._lock = threading.Lock()
        self._pool = ThreadPoolExecutor(max_workers=2, thread_name_prefix="rdns")

    def get(self, ip: str) -> str | None:
        with self._lock:
            if ip in self._names:
                return self._names[ip]
            self._names[ip] = None
        self._pool.submit(self._lookup, ip)
        return None

    def _lookup(self, ip: str) -> None:
        try:
            name = socket.gethostbyaddr(ip)[0].split(".")[0]
        except OSError:
            name = None
        with self._lock:
            self._names[ip] = name


class StreamRegistry:
    def __init__(self):
        self._lock = threading.Lock()
        self._conns: dict[int, Connection] = {}
        self._ids = itertools.count(1)
        self.device_names = DeviceNames()

    def open(self, client_ip: str, user_agent: str, path: str, size: int, start: int) -> Connection:
        conn = Connection(next(self._ids), client_ip, user_agent, path, size, start)
        with self._lock:
            self._conns[conn.id] = conn
            self._prune()
        return conn

    def progress(self, conn: Connection, nbytes: int) -> None:
        conn.position += nbytes
        conn.sent += nbytes
        conn.last_activity = time.monotonic()

    def close(self, conn: Connection, completed: bool = False) -> None:
        now = time.monotonic()
        stalled = now - conn.last_activity
        conn.open = False
        conn.last_activity = now
        duration = now - conn.opened_at
        # Skip the tiny reads players make to probe a file; log real playback.
        if conn.sent >= LOG_MIN_BYTES or duration >= LOG_MIN_SECONDS:
            pct = round(100 * conn.position / conn.size) if conn.size else 0
            # "stopped early" means the player hung up or the connection dropped;
            # a long gap since the last data points at the network.
            log.info("Stream %s: %s to %s, %.1f MB in %.0f s, at %d%% of the file, "
                     "last data %.0f s before",
                     "finished" if completed else "stopped early", os.path.basename(conn.path),
                     conn.client_ip, conn.sent / 1e6, duration, pct, stalled)

    def any_active(self) -> bool:
        now = time.monotonic()
        with self._lock:
            return any(c.open or now - c.last_activity < LINGER_SECONDS for c in self._conns.values())

    def sessions(self) -> list[dict]:
        """One row per (device, file). Players open several connections per file
        (probing the end for an index, re-opening on seek), so group them and use
        the connection that has sent the most bytes for progress."""
        now = time.monotonic()
        groups: dict[tuple[str, str], list[Connection]] = {}
        with self._lock:
            for c in self._conns.values():
                if c.open or now - c.last_activity < LINGER_SECONDS:
                    groups.setdefault((c.client_ip, c.path), []).append(c)
        rows = []
        for (ip, path), conns in groups.items():
            open_conns = [c for c in conns if c.open]
            main = max(open_conns or conns, key=lambda c: (c.sent, c.last_activity))
            rows.append({
                "file": os.path.basename(path),
                "ip": ip,
                "device": self.device_names.get(ip) or ip,
                "player": guess_player(main.user_agent),
                "progress": round(min(1.0, main.position / main.size), 3) if main.size else 0,
                "active": bool(open_conns),
                "started": min(c.opened_at for c in conns),
            })
        rows.sort(key=lambda r: r["started"])
        for row in rows:
            del row["started"]
        return rows

    def _prune(self) -> None:
        now = time.monotonic()
        for cid in [cid for cid, c in self._conns.items()
                    if not c.open and now - c.last_activity > FORGET_SECONDS]:
            del self._conns[cid]
