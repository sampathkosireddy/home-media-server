"""Stop Windows from sleeping while something is streaming.

SetThreadExecutionState is tied to the calling thread, so call it from one
long-lived thread (see BackgroundTasks in controller.py).
"""

from __future__ import annotations

import sys

ES_CONTINUOUS = 0x80000000
ES_SYSTEM_REQUIRED = 0x00000001


def set_keep_awake(on: bool) -> None:
    if sys.platform != "win32":
        return
    import ctypes

    flags = ES_CONTINUOUS | (ES_SYSTEM_REQUIRED if on else 0)
    ctypes.windll.kernel32.SetThreadExecutionState(flags)
