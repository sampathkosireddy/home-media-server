import logging
import socket
import sys
import threading
import urllib.request

import pytest

from mediaserver.httpserver import (STREAM_RETRANSMIT_SECONDS, TCP_MAXRT, StreamingConnection,
                                    keep_retransmitting, make_server)


@pytest.fixture
def connected_pair():
    with socket.create_server(("127.0.0.1", 0)) as listener:
        client = socket.create_connection(listener.getsockname())
        server_side, _ = listener.accept()
    yield server_side
    server_side.close()
    client.close()


@pytest.mark.skipif(sys.platform != "win32", reason="TCP_MAXRT is a Windows socket option")
def test_keep_retransmitting_sets_the_windows_timeout(connected_pair):
    keep_retransmitting(connected_pair, 120)
    assert connected_pair.getsockopt(socket.IPPROTO_TCP, TCP_MAXRT) == 120


def test_keep_retransmitting_ignores_errors():
    sock = socket.socket()
    sock.close()
    keep_retransmitting(sock, 120)  # closed socket: logged, not raised


def test_error_log_goes_to_the_log_not_stderr(caplog, monkeypatch):
    monkeypatch.setattr(sys, "stderr", None)  # like the packaged windowed app
    server = make_server(("127.0.0.1", 0), lambda env, start: [], numthreads=1, server_name="t")
    with caplog.at_level(logging.DEBUG, logger="mediaserver.http"):
        server.error_log("routine hang-up", level=logging.INFO)
        server.error_log("something broke", level=logging.ERROR)
    levels = {r.getMessage(): r.levelno for r in caplog.records}
    assert levels == {"routine hang-up": logging.DEBUG, "something broke": logging.ERROR}


def test_streaming_server_serves_and_sets_the_timeout(monkeypatch):
    seen = []
    monkeypatch.setattr("mediaserver.httpserver.keep_retransmitting",
                        lambda sock, seconds: seen.append(seconds))

    def app(environ, start_response):
        start_response("200 OK", [("Content-Type", "text/plain")])
        return [b"hello"]

    server = make_server(("127.0.0.1", 0), app, numthreads=2, server_name="t", streaming=True)
    assert server.ConnectionClass is StreamingConnection
    server.prepare()
    thread = threading.Thread(target=server.serve, daemon=True)
    thread.start()
    try:
        port = server.bind_addr[1]
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        with opener.open(f"http://127.0.0.1:{port}/", timeout=5) as resp:
            assert resp.read() == b"hello"
    finally:
        server.stop()
        thread.join(5)
    assert seen == [STREAM_RETRANSMIT_SECONDS]
