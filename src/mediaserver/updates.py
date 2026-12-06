"""Checking GitHub for a newer version of the Windows app.

The repository's releases hold both apps: the Windows app is tagged "v1.2.3"
and the Android app "android-v1.2.3". While the app runs, it asks GitHub's
API for the release list at most once a day. Nothing is sent but the request
itself, and only links into this repository's releases are ever opened.
"""

from __future__ import annotations

import json
import logging
import re
import threading
import time
import urllib.request
from dataclasses import asdict, dataclass
from typing import Callable

from . import __version__

log = logging.getLogger(__name__)

RELEASES_API = "https://api.github.com/repos/sampathkosireddy/home-media-server/releases?per_page=30"
RELEASES_PAGE = "https://github.com/sampathkosireddy/home-media-server/releases/"
CHECK_EVERY = 24 * 60 * 60
_WINDOWS_TAG = re.compile(r"v(\d+(?:\.\d+)*)")
_VERSION = re.compile(r"\d+(?:\.\d+)*")


@dataclass(frozen=True)
class Release:
    version: str
    url: str  # the installer download, or the release page if it has none


def parse_version(text: str) -> tuple[int, ...] | None:
    """"0.10.2" as (0, 10, 2); None unless it's plain numbers and dots."""
    if not isinstance(text, str) or not _VERSION.fullmatch(text):
        return None
    return tuple(int(part) for part in text.split("."))


def is_newer(candidate: str, installed: str) -> bool:
    """Number by number, so 0.10.0 is newer than 0.9.0, and 1.0 equals 1.0.0."""
    a, b = parse_version(candidate), parse_version(installed)
    if a is None or b is None:
        return False
    width = max(len(a), len(b))
    return a + (0,) * (width - len(a)) > b + (0,) * (width - len(b))


def is_ours(url: object) -> bool:
    return isinstance(url, str) and url.startswith(RELEASES_PAGE)


def newest(releases: list) -> Release | None:
    """The newest finished Windows release in GitHub's release list."""
    best: Release | None = None
    for r in releases:
        if not isinstance(r, dict) or r.get("draft") or r.get("prerelease"):
            continue
        match = _WINDOWS_TAG.fullmatch(str(r.get("tag_name", "")))
        if not match:
            continue  # the Android app's releases, or odd tags
        version = match.group(1)
        assets = [a for a in r.get("assets") or [] if isinstance(a, dict)]
        installer = next((a.get("browser_download_url") for a in assets
                          if str(a.get("name", "")).lower().endswith(".exe")), None)
        url = installer if is_ours(installer) else r.get("html_url")
        if not is_ours(url):
            continue
        if best is None or is_newer(version, best.version):
            best = Release(version, url)
    return best


def fetch_releases(timeout: float = 10) -> list:
    request = urllib.request.Request(RELEASES_API, headers={
        "Accept": "application/vnd.github+json",
        "User-Agent": f"HomeMediaServer-Windows/{__version__}",
    })
    with urllib.request.urlopen(request, timeout=timeout) as response:  # noqa: S310 - fixed https URL
        data = json.load(response)
    if not isinstance(data, list):
        raise ValueError("Unexpected reply from GitHub")
    return data


class UpdateChecker:
    """Checks at most once a day while turned on, and remembers what it found
    in the config, so a newer version shows straight away on the next start."""

    WAKE_EVERY = 60 * 60
    FIRST_CHECK_DELAY = 15  # let the app start up first

    def __init__(self, config, fetch: Callable[[], list] = fetch_releases,
                 installed: str = __version__, clock: Callable[[], float] = time.time):
        self.config = config
        self.fetch = fetch
        self.installed = installed
        self.clock = clock
        self.checking = False
        self._lock = threading.Lock()
        self._listeners: list[Callable[[Release], None]] = []
        self._stop = threading.Event()
        self._thread: threading.Thread | None = None

    def on_new_release(self, listener: Callable[[Release], None]) -> None:
        """Called when a check finds a newer version than it knew about before."""
        self._listeners.append(listener)

    @property
    def available(self) -> Release | None:
        s = self.config.get()
        if is_newer(s.latest_version, self.installed) and is_ours(s.latest_url):
            return Release(s.latest_version, s.latest_url)
        return None

    def status(self) -> dict:
        s = self.config.get()
        available = self.available
        return {
            "available": asdict(available) if available else None,
            "up_to_date": bool(s.update_checked_at) and available is None,
            "checking": self.checking,
            "auto": s.check_for_updates,
        }

    def due(self) -> bool:
        s = self.config.get()
        age = self.clock() - s.update_checked_at
        return s.check_for_updates and (age >= CHECK_EVERY or age < 0)

    def check(self) -> Release | None:
        """Ask GitHub now. Returns the newest Windows release (maybe this one);
        raises if GitHub can't be reached."""
        with self._lock:
            before = self.available
            self.checking = True
            try:
                release = newest(self.fetch())
            finally:
                self.checking = False
            self.config.update(update_checked_at=int(self.clock()),
                               latest_version=release.version if release else "",
                               latest_url=release.url if release else "")
            found = self.available
        if found is not None and found != before:
            log.info("Version %s is available", found.version)
            for listener in list(self._listeners):
                try:
                    listener(found)
                except Exception:  # noqa: BLE001 - a failed notification mustn't stop checks
                    log.exception("Update listener failed")
        return release

    def check_soon(self) -> None:
        """Check in the background now if a check is due (e.g. just turned on)."""
        if self.due():
            threading.Thread(target=self._quiet_check, name="update-check-now", daemon=True).start()

    def _quiet_check(self) -> None:
        try:
            self.check()
        except Exception as exc:  # noqa: BLE001 - offline, GitHub down, rate limit...
            log.info("Update check failed: %s", exc)

    def start(self) -> None:
        self._thread = threading.Thread(target=self._loop, name="update-check", daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._stop.set()
        if self._thread is not None:
            self._thread.join(timeout=3)

    def _loop(self) -> None:
        if self._stop.wait(self.FIRST_CHECK_DELAY):
            return
        while True:
            if self.due():
                self._quiet_check()
            if self._stop.wait(self.WAKE_EVERY):
                return
