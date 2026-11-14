"""The cheroot web servers, set up for this app."""

from __future__ import annotations

import logging
import socket
import sys

from cheroot import server as cheroot_server
from cheroot import wsgi

log = logging.getLogger("mediaserver.http")

# Winsock's TCP_MAXRT (ws2ipdef.h): seconds to keep retransmitting unacknowledged
# data before dropping the connection. Python doesn't name it.
TCP_MAXRT = getattr(socket, "TCP_MAXRT", 5)

# Windows drops a connection after about 20 s without acknowledgement, which a
# short Wi-Fi hiccup can cause. If the TV doesn't hear about it, some players
# (Nova) wait on that connection forever. Keep retrying through the hiccup so
# the stream just continues once Wi-Fi is back.
STREAM_RETRANSMIT_SECONDS = 120


def _error_log(msg: str = "", level: int = logging.INFO, traceback: bool = False) -> None:
    """cheroot writes these to stderr, which the packaged (windowed) app doesn't have.
    Routine ones (a client hanging up) are debug noise."""
    log.log(level if level >= logging.WARNING else logging.DEBUG, "%s", msg, exc_info=traceback)


def keep_retransmitting(sock: socket.socket, seconds: int) -> None:
    try:
        if sys.platform == "win32":
            sock.setsockopt(socket.IPPROTO_TCP, TCP_MAXRT, seconds)
        elif hasattr(socket, "TCP_USER_TIMEOUT"):
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_USER_TIMEOUT, seconds * 1000)
    except OSError as exc:
        log.debug("Couldn't set the retransmission timeout: %s", exc)


class StreamingConnection(cheroot_server.HTTPConnection):
    """A connection from the TV, which survives short Wi-Fi drops."""

    def __init__(self, server, sock, makefile=cheroot_server.MakeFile):
        super().__init__(server, sock, makefile)
        keep_retransmitting(sock, STREAM_RETRANSMIT_SECONDS)


def make_server(bind_addr: tuple[str, int], app, *, numthreads: int, server_name: str,
                timeout: int = 10, streaming: bool = False) -> wsgi.Server:
    server = wsgi.Server(bind_addr, app, numthreads=numthreads, server_name=server_name,
                         shutdown_timeout=1, timeout=timeout)
    server.error_log = _error_log
    if streaming:
        server.ConnectionClass = StreamingConnection
    return server
