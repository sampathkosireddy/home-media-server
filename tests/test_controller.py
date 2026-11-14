import gc
import socket
import threading
import time

import pytest
from cheroot import wsgi

from mediaserver.controller import LAN_SOCKET_TIMEOUT, _stop_http
from mediaserver.lan_app import create_lan_app
from mediaserver.library import root_id_for


# cheroot's buffered writer complains when it's garbage-collected after we closed its socket.
@pytest.mark.filterwarnings("ignore::pytest.PytestUnraisableExceptionWarning")
def test_stop_does_not_hang_on_a_paused_player(ctx, media_dir):
    """A paused TV keeps its connection open without reading. Stopping must not wait for it."""
    (media_dir / "big.mkv").write_bytes(b"\0" * (32 * 1024 * 1024))
    server = wsgi.Server(("127.0.0.1", 0), create_lan_app(ctx), numthreads=4, shutdown_timeout=1,
                         timeout=LAN_SOCKET_TIMEOUT)
    server.prepare()
    serve_thread = threading.Thread(target=server.serve, daemon=True)
    serve_thread.start()

    client = socket.create_connection(("127.0.0.1", server.bind_addr[1]))
    client.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 4096)
    client.sendall(f"GET /media/{root_id_for(str(media_dir))}/big.mkv HTTP/1.1\r\nHost: x\r\n\r\n".encode())
    assert client.recv(1024).startswith(b"HTTP/1.1 200")
    time.sleep(0.5)  # server fills the socket buffers and blocks in send
    assert ctx.streams.any_active()

    started = time.monotonic()
    _stop_http(server)
    serve_thread.join(3)
    elapsed = time.monotonic() - started
    client.close()

    assert not serve_thread.is_alive()
    assert elapsed < 5, f"stop took {elapsed:.1f}s"
    assert all(not row["active"] for row in ctx.streams.sessions())
    gc.collect()  # collect the closed connection's writer here, inside the warning filter
