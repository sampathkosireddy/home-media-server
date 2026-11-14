"""Serving file bytes over HTTP with Range support (needed for seeking)."""

from __future__ import annotations

import os
import re
from typing import Callable

from flask import Request, Response
from werkzeug.http import http_date

from .library import Entry

CHUNK_SIZE = 512 * 1024

# DLNA.ORG_OP=01: byte seeking supported. FLAGS: streaming transfer mode, DLNA 1.5.
DLNA_FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"


def protocol_info(mime: str) -> str:
    return f"http-get:*:{mime}:{DLNA_FEATURES}"


class RangeNotSatisfiable(Exception):
    pass


_RANGE = re.compile(r"^\s*bytes\s*=\s*(\d*)\s*-\s*(\d*)\s*$", re.IGNORECASE)


def parse_range(header: str | None, size: int) -> tuple[int, int] | None:
    """Return (start, end) inclusive, None to send the whole file, or raise.

    Handles "bytes=N-M", the open-ended "bytes=N-" that players send when
    seeking, and the suffix form "bytes=-N". Multi-range requests are ignored
    (we answer with the whole file), which HTTP allows.
    """
    if not header or "," in header:
        return None
    match = _RANGE.match(header)
    if not match:
        return None
    first, last = match.groups()
    if not first and not last:
        return None
    if not first:
        suffix = int(last)
        if suffix == 0 or size == 0:
            raise RangeNotSatisfiable
        return max(0, size - suffix), size - 1
    start = int(first)
    if last and int(last) < start:
        return None  # malformed; HTTP says to ignore it
    if start >= size:
        raise RangeNotSatisfiable
    end = min(int(last), size - 1) if last else size - 1
    return start, end


class FileStream:
    """WSGI body that reads a byte range lazily and reports progress.

    The server always calls close(), even if the client disconnects before
    the first chunk, so `on_close` fires exactly once. It gets True if the
    whole range was read.
    """

    def __init__(self, path: str, start: int, length: int,
                 on_chunk: Callable[[int], None] | None = None,
                 on_close: Callable[[bool], None] | None = None,
                 chunk_size: int = CHUNK_SIZE):
        self._path = path
        self._start = start
        self._remaining = length
        self._on_chunk = on_chunk
        self._on_close = on_close
        self._chunk_size = chunk_size
        self._file = None
        self._closed = False

    def __iter__(self):
        return self

    def __next__(self) -> bytes:
        if self._closed or self._remaining <= 0:
            raise StopIteration
        if self._file is None:
            self._file = open(self._path, "rb")  # noqa: SIM115 - closed in close()
            self._file.seek(self._start)
        data = self._file.read(min(self._chunk_size, self._remaining))
        if not data:
            raise StopIteration
        self._remaining -= len(data)
        if self._on_chunk:
            self._on_chunk(len(data))
        return data

    def close(self) -> None:
        if self._closed:
            return
        self._closed = True
        if self._file is not None:
            self._file.close()
        if self._on_close:
            self._on_close(self._remaining <= 0)


def media_response(entry: Entry, request: Request, streams=None) -> Response:
    st = os.stat(entry.path)
    size = st.st_size
    headers = {
        "Content-Type": entry.mime,
        "Accept-Ranges": "bytes",
        "Last-Modified": http_date(st.st_mtime),
        "Cache-Control": "no-cache",
        "transferMode.dlna.org": "Streaming",
        "contentFeatures.dlna.org": DLNA_FEATURES,
    }
    try:
        byte_range = parse_range(request.headers.get("Range"), size)
    except RangeNotSatisfiable:
        headers["Content-Range"] = f"bytes */{size}"
        return Response(b"", 416, headers)

    if byte_range:
        start, end = byte_range
        status = 206
        headers["Content-Range"] = f"bytes {start}-{end}/{size}"
    else:
        start, end, status = 0, size - 1, 200
    length = max(0, end - start + 1)
    headers["Content-Length"] = str(length)

    if request.method == "HEAD" or length == 0:
        return Response(iter(()), status, headers, direct_passthrough=True)

    on_chunk = on_close = None
    if streams is not None:
        conn = streams.open(
            client_ip=request.remote_addr or "?",
            user_agent=request.headers.get("User-Agent", ""),
            path=entry.path,
            size=size,
            start=start,
        )
        on_chunk = lambda n: streams.progress(conn, n)  # noqa: E731
        on_close = lambda completed: streams.close(conn, completed)  # noqa: E731
    body = FileStream(entry.path, start, length, on_chunk, on_close)
    return Response(body, status, headers, direct_passthrough=True)
