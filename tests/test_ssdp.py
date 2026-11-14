import threading

from mediaserver.dlna import ssdp
from mediaserver.dlna.ssdp import (SSDPServer, matching_targets, notify_message, parse_message,
                                   search_response)

UUID = "1234abcd-0000-0000-0000-000000000000"
MSEARCH = (
    b"M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n"
    b'MAN: "ssdp:discover"\r\nMX: 1\r\nST: ssdp:all\r\nUSER-AGENT: Android UPnP/1.0 VLC\r\n\r\n'
)


def test_parse_message():
    start, headers = parse_message(MSEARCH)
    assert start == "M-SEARCH * HTTP/1.1"
    assert headers["MAN"] == '"ssdp:discover"'
    assert headers["ST"] == "ssdp:all"


def test_matching_targets():
    assert len(matching_targets("ssdp:all", UUID)) == 5
    ms = "urn:schemas-upnp-org:device:MediaServer:1"
    assert matching_targets(ms, UUID) == [(ms, f"uuid:{UUID}::{ms}")]
    assert matching_targets(f"uuid:{UUID}", UUID) == [(f"uuid:{UUID}", f"uuid:{UUID}")]
    assert matching_targets("urn:schemas-upnp-org:device:MediaRenderer:1", UUID) == []


def test_search_response_format():
    text = search_response("upnp:rootdevice", "uuid:x::upnp:rootdevice", "http://192.168.1.5:8200/d.xml").decode()
    assert text.startswith("HTTP/1.1 200 OK\r\n")
    assert "\r\nLOCATION: http://192.168.1.5:8200/d.xml\r\n" in text
    assert "\r\nST: upnp:rootdevice\r\n" in text
    assert text.endswith("\r\n\r\n")


def test_notify_messages():
    alive = notify_message("upnp:rootdevice", "usn", "http://x/d.xml", alive=True).decode()
    assert "NTS: ssdp:alive" in alive and "LOCATION: http://x/d.xml" in alive
    bye = notify_message("upnp:rootdevice", "usn", None, alive=False).decode()
    assert "NTS: ssdp:byebye" in bye and "LOCATION" not in bye


class FakeSocket:
    def __init__(self):
        self.sent = []
        self.done = threading.Event()

    def sendto(self, data, addr):
        self.sent.append((data.decode(), addr))
        if len(self.sent) == 5:
            self.done.set()


def test_server_answers_msearch_with_the_right_address(monkeypatch):
    monkeypatch.setattr(ssdp, "local_ip_for", lambda ip: "192.168.1.5")
    server = SSDPServer(UUID, 8200, get_interfaces=lambda: [])
    server._sock = FakeSocket()
    server._handle(MSEARCH, ("192.168.1.20", 50000))
    assert server._sock.done.wait(3)
    sts = set()
    for text, addr in server._sock.sent:
        assert addr == ("192.168.1.20", 50000)
        assert "LOCATION: http://192.168.1.5:8200/dlna/description.xml" in text
        sts.add(parse_message(text.encode())[1]["ST"])
    assert "urn:schemas-upnp-org:device:MediaServer:1" in sts and len(sts) == 5


def test_server_ignores_other_traffic(monkeypatch):
    monkeypatch.setattr(ssdp, "local_ip_for", lambda ip: "192.168.1.5")
    server = SSDPServer(UUID, 8200, get_interfaces=lambda: [])
    server._sock = FakeSocket()
    server._handle(b"NOTIFY * HTTP/1.1\r\nNT: upnp:rootdevice\r\n\r\n", ("192.168.1.20", 1900))
    server._handle(MSEARCH.replace(b"ssdp:all", b"urn:schemas-upnp-org:device:MediaRenderer:1"),
                   ("192.168.1.20", 50000))
    assert not server._sock.done.wait(1.2)
    assert server._sock.sent == []
