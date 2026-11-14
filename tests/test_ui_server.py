import socket
import time

from mediaserver.app import UiServer
from mediaserver.controller import BackgroundTasks, ServerController
from mediaserver.ui_api import create_ui_app


def test_reply_survives_a_late_request_body(ctx):
    """A caller (like a second copy of the app) sends the body in a second packet
    and asks to close. The reply must still reach it, not a connection reset."""
    app = create_ui_app(ctx, ServerController(ctx), BackgroundTasks(ctx), "tok")
    ui = UiServer(app)
    port = ui.start()
    app.config["ALLOWED_HOSTS"] = {f"127.0.0.1:{port}"}
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=5) as s:
            s.sendall(b"POST /api/show HTTP/1.1\r\nHost: 127.0.0.1:%d\r\nX-Api-Token: tok\r\n"
                      b"Content-Type: application/json\r\nContent-Length: 2\r\n"
                      b"Connection: close\r\n\r\n" % port)
            time.sleep(0.3)
            s.sendall(b"{}")
            time.sleep(0.3)
            data = b""
            while chunk := s.recv(4096):
                data += chunk
    finally:
        ui.stop()
    assert data.startswith(b"HTTP/1.1 200")
    assert b'"ok":true' in data
