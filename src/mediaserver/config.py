"""User settings, stored as JSON in %APPDATA%\\HomeMediaServer\\config.json."""

from __future__ import annotations

import copy
import getpass
import json
import logging
import os
import socket
import threading
import uuid
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Callable

from . import APP_ID
from .idle import DEFAULT_IDLE_MINUTES, IDLE_CHOICES

log = logging.getLogger(__name__)


def app_data_dir() -> Path:
    """Where config and logs live. HOME_MEDIA_SERVER_DATA overrides it (for testing)."""
    override = os.environ.get("HOME_MEDIA_SERVER_DATA")
    path = Path(override) if override else Path(os.environ.get("APPDATA") or Path.home()) / APP_ID
    path.mkdir(parents=True, exist_ok=True)
    return path


def default_friendly_name() -> str:
    try:
        user = getpass.getuser()
    except Exception:  # noqa: BLE001 - getuser can fail in odd environments
        user = ""
    return f"{user}'s laptop" if user else socket.gethostname()


@dataclass
class Settings:
    friendly_name: str = field(default_factory=default_friendly_name)
    media_port: int = 8200
    folders: list[str] = field(default_factory=list)
    keep_awake: bool = True
    close_to_tray: bool = True
    device_uuid: str = ""
    # Turn sharing off after this many minutes with nothing played; 0 means never.
    stop_when_idle_minutes: int = DEFAULT_IDLE_MINUTES
    # Updates: look for a newer version once a day, and what the last check found.
    check_for_updates: bool = True
    update_checked_at: int = 0
    latest_version: str = ""
    latest_url: str = ""


_FIELD_TYPES = {
    "friendly_name": str,
    "media_port": int,
    "folders": list,
    "keep_awake": bool,
    "close_to_tray": bool,
    "device_uuid": str,
    "stop_when_idle_minutes": int,
    "check_for_updates": bool,
    "update_checked_at": int,
    "latest_version": str,
    "latest_url": str,
}


class Config:
    """Thread-safe access to Settings, saved to disk after every change."""

    def __init__(self, path: Path | None = None):
        self.path = path or app_data_dir() / "config.json"
        self._lock = threading.RLock()
        self._listeners: list[Callable[[set[str]], None]] = []
        self._settings = self._load()

    def _load(self) -> Settings:
        settings = Settings()
        data: dict = {}
        if self.path.exists():
            try:
                data = json.loads(self.path.read_text(encoding="utf-8-sig"))  # tolerate a BOM
            except (OSError, ValueError) as exc:
                log.warning("Couldn't read %s (%s); using defaults", self.path, exc)
        for key, expected in _FIELD_TYPES.items():
            value = data.get(key)
            if isinstance(value, expected) and not (expected is int and isinstance(value, bool)):
                setattr(settings, key, value)
        settings.folders = [f for f in settings.folders if isinstance(f, str)]
        if not settings.friendly_name.strip():
            settings.friendly_name = default_friendly_name()
        if not 1024 <= settings.media_port <= 65535:
            settings.media_port = 8200
        if settings.stop_when_idle_minutes not in IDLE_CHOICES:
            settings.stop_when_idle_minutes = DEFAULT_IDLE_MINUTES
        if not settings.device_uuid:
            settings.device_uuid = str(uuid.uuid4())
            self._save(settings)
        return settings

    def get(self) -> Settings:
        with self._lock:
            return copy.deepcopy(self._settings)

    def update(self, **changes) -> Settings:
        with self._lock:
            changed: set[str] = set()
            for key, value in changes.items():
                if key not in _FIELD_TYPES:
                    raise KeyError(key)
                if getattr(self._settings, key) != value:
                    setattr(self._settings, key, value)
                    changed.add(key)
            if changed:
                self._save(self._settings)
            snapshot = copy.deepcopy(self._settings)
        if changed:
            for listener in list(self._listeners):
                try:
                    listener(changed)
                except Exception:  # noqa: BLE001 - one bad listener mustn't break saving
                    log.exception("Settings listener failed")
        return snapshot

    def on_change(self, listener: Callable[[set[str]], None]) -> None:
        self._listeners.append(listener)

    def _save(self, settings: Settings) -> None:
        tmp = self.path.with_suffix(".tmp")
        tmp.write_text(json.dumps(asdict(settings), indent=2), encoding="utf-8")
        os.replace(tmp, self.path)
