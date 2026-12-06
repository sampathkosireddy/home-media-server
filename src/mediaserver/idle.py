"""Turning sharing off after a while with nothing played.

Browsing and playing count as activity (the TV-facing app touches the timer);
the TVs' automatic discovery doesn't, or a TV left on would keep sharing on
for ever.
"""

from __future__ import annotations

import logging
import threading
import time
from typing import Callable

log = logging.getLogger(__name__)

IDLE_CHOICES = (0, 30, 60, 120, 240)  # minutes; 0 means never
DEFAULT_IDLE_MINUTES = 120


def idle_label(minutes: int) -> str:
    """"30 minutes", "1 hour", "2 hours"."""
    if minutes <= 0:
        return "never"
    if minutes % 60:
        return f"{minutes} minutes"
    return "1 hour" if minutes == 60 else f"{minutes // 60} hours"


class IdleTimer:
    def __init__(self, clock: Callable[[], float] = time.time):
        self.clock = clock
        self._last = clock()

    def touch(self) -> None:
        """Something happened: start counting again."""
        self._last = self.clock()

    def stops_at(self, minutes: int) -> float | None:
        """When sharing turns off if nothing happens, or None if it never will."""
        return None if minutes <= 0 else self._last + minutes * 60

    def expired(self, minutes: int) -> bool:
        return minutes > 0 and self.clock() >= self._last + minutes * 60


class IdleWatcher:
    """Checks every few seconds while sharing, and turns it off when time is up."""

    INTERVAL = 5

    def __init__(self, ctx, controller):
        self.ctx = ctx
        self.controller = controller
        self.timer: IdleTimer = ctx.activity
        self.stopped_after: int | None = None  # minutes, when it turned sharing off itself
        self._listeners: list[Callable[[int], None]] = []
        self._stop = threading.Event()
        self._thread: threading.Thread | None = None
        controller.on_state_change(self._on_state_change)
        ctx.config.on_change(self._on_settings_changed)

    def on_idle_stop(self, listener: Callable[[int], None]) -> None:
        """Called with the minutes waited, after sharing was turned off for being idle."""
        self._listeners.append(listener)

    def _on_state_change(self) -> None:
        if self.controller.running:  # sharing (re)started: count from now
            self.timer.touch()
            self.stopped_after = None

    def _on_settings_changed(self, changed: set[str]) -> None:
        if "stop_when_idle_minutes" in changed:
            self.timer.touch()  # changing the setting counts as using the app

    def status(self) -> dict:
        minutes = self.ctx.config.get().stop_when_idle_minutes
        counting = self.controller.running and not self.ctx.streams.any_active()
        return {
            "minutes": minutes,
            "stops_at": self.timer.stops_at(minutes) if counting else None,
            "stopped_after": self.stopped_after,
        }

    def check(self) -> bool:
        """Turn sharing off if it has been idle too long. True if it did."""
        if not self.controller.running:
            return False
        if self.ctx.streams.any_active():
            self.timer.touch()
            return False
        minutes = self.ctx.config.get().stop_when_idle_minutes
        if not self.timer.expired(minutes):
            return False
        log.info("Nothing played for %s; turning sharing off", idle_label(minutes))
        self.controller.stop()
        self.stopped_after = minutes
        for listener in list(self._listeners):
            try:
                listener(minutes)
            except Exception:  # noqa: BLE001 - a failed notification mustn't break the watcher
                log.exception("Idle listener failed")
        return True

    def start(self) -> None:
        self._thread = threading.Thread(target=self._loop, name="idle-watch", daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._stop.set()
        if self._thread is not None:
            self._thread.join(timeout=3)

    def _loop(self) -> None:
        while not self._stop.wait(self.INTERVAL):
            try:
                self.check()
            except Exception:  # noqa: BLE001 - keep watching
                log.exception("Idle check failed")
