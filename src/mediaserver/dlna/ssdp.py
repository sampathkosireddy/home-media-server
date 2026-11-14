"""SSDP: answers "who's out there?" multicasts so players find this server on their own.

Listens on UDP 239.255.255.250:1900, replies to M-SEARCH, and periodically
announces itself with NOTIFY ssdp:alive (ssdp:byebye on shutdown).
"""

from __future__ import annotations

import logging
import platform
import random
import socket
import struct
import threading
import time
from email.utils import formatdate
from typing import Callable

from .. import APP_ID, __version__
from ..netinfo import Interface, lan_interfaces, local_ip_for
from . import CDS_TYPE, CMS_TYPE, DEVICE_TYPE
from .descriptions import DESCRIPTION_PATH

log = logging.getLogger(__name__)

SSDP_ADDR = "239.255.255.250"
SSDP_PORT = 1900
MAX_AGE = 1800
ANNOUNCE_INTERVAL = 120
INTERFACE_CHECK_INTERVAL = 15
SERVER_HEADER = f"{platform.system()}/{platform.release()} UPnP/1.0 {APP_ID}/{__version__}"


def parse_message(data: bytes) -> tuple[str, dict[str, str]]:
    """Return (start line, {UPPERCASE header: value})."""
    text = data.decode("utf-8", errors="replace")
    lines = text.split("\r\n") if "\r\n" in text else text.split("\n")
    headers = {}
    for line in lines[1:]:
        if ":" in line:
            key, _, value = line.partition(":")
            headers[key.strip().upper()] = value.strip()
    return lines[0].strip(), headers


def notification_targets(device_uuid: str) -> list[tuple[str, str]]:
    """(NT/ST, USN) pairs this device advertises."""
    udn = f"uuid:{device_uuid}"
    return [
        ("upnp:rootdevice", f"{udn}::upnp:rootdevice"),
        (udn, udn),
        (DEVICE_TYPE, f"{udn}::{DEVICE_TYPE}"),
        (CDS_TYPE, f"{udn}::{CDS_TYPE}"),
        (CMS_TYPE, f"{udn}::{CMS_TYPE}"),
    ]


def matching_targets(st: str, device_uuid: str) -> list[tuple[str, str]]:
    targets = notification_targets(device_uuid)
    if st == "ssdp:all":
        return targets
    return [t for t in targets if t[0] == st]


def search_response(st: str, usn: str, location: str) -> bytes:
    return (
        "HTTP/1.1 200 OK\r\n"
        f"CACHE-CONTROL: max-age={MAX_AGE}\r\n"
        f"DATE: {formatdate(usegmt=True)}\r\n"
        "EXT:\r\n"
        f"LOCATION: {location}\r\n"
        f"SERVER: {SERVER_HEADER}\r\n"
        f"ST: {st}\r\n"
        f"USN: {usn}\r\n"
        "Content-Length: 0\r\n\r\n"
    ).encode()


def notify_message(nt: str, usn: str, location: str | None, alive: bool) -> bytes:
    lines = [
        "NOTIFY * HTTP/1.1",
        f"HOST: {SSDP_ADDR}:{SSDP_PORT}",
        f"NT: {nt}",
        f"NTS: {'ssdp:alive' if alive else 'ssdp:byebye'}",
        f"USN: {usn}",
    ]
    if alive:
        lines[2:2] = [f"CACHE-CONTROL: max-age={MAX_AGE}", f"LOCATION: {location}",
                      f"SERVER: {SERVER_HEADER}"]
    return ("\r\n".join(lines) + "\r\n\r\n").encode()


class SSDPServer:
    def __init__(self, device_uuid: str, http_port: int,
                 get_interfaces: Callable[[], list[Interface]] = lan_interfaces):
        self.device_uuid = device_uuid
        self.http_port = http_port
        self._get_interfaces = get_interfaces
        self._sock: socket.socket | None = None
        self._stop = threading.Event()
        self._threads: list[threading.Thread] = []
        self._joined: set[str] = set()
        self._interfaces: list[Interface] = []

    def location(self, ip: str) -> str:
        return f"http://{ip}:{self.http_port}{DESCRIPTION_PATH}"

    # -- lifecycle ---------------------------------------------------------

    def start(self) -> None:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM, socket.IPPROTO_UDP)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        sock.bind(("", SSDP_PORT))  # Windows can't bind to the multicast address itself
        sock.settimeout(1.0)
        self._sock = sock
        self._refresh_interfaces()
        self._stop.clear()
        self._threads = [
            threading.Thread(target=self._receive_loop, name="ssdp-recv", daemon=True),
            threading.Thread(target=self._announce_loop, name="ssdp-announce", daemon=True),
        ]
        for t in self._threads:
            t.start()
        log.info("SSDP listening on %s:%d (interfaces: %s)", SSDP_ADDR, SSDP_PORT,
                 ", ".join(f"{i.name}={i.ip}" for i in self._interfaces) or "none")

    def stop(self) -> None:
        if self._sock is None:
            return
        self._send_notify(alive=False)
        self._stop.set()
        for t in self._threads:
            t.join(timeout=3)
        self._sock.close()
        self._sock = None
        self._joined.clear()

    def reannounce(self) -> None:
        """Say goodbye and hello again so players refresh our name."""
        self._send_notify(alive=False)
        time.sleep(0.2)
        self._send_notify(alive=True)

    # -- internals ---------------------------------------------------------

    def _refresh_interfaces(self) -> bool:
        interfaces = self._get_interfaces()
        changed = {i.ip for i in interfaces} != {i.ip for i in self._interfaces}
        self._interfaces = interfaces
        for iface in interfaces:
            if iface.ip in self._joined or self._sock is None:
                continue
            mreq = struct.pack("4s4s", socket.inet_aton(SSDP_ADDR), socket.inet_aton(iface.ip))
            try:
                self._sock.setsockopt(socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP, mreq)
                self._joined.add(iface.ip)
            except OSError as exc:
                log.warning("Couldn't join SSDP group on %s (%s): %s", iface.name, iface.ip, exc)
        return changed

    def _receive_loop(self) -> None:
        while not self._stop.is_set():
            try:
                data, addr = self._sock.recvfrom(8192)
            except (TimeoutError, ConnectionResetError):
                # Windows reports an earlier reply's "port unreachable" ICMP as a reset.
                continue
            except OSError:
                if self._stop.is_set():
                    break
                time.sleep(0.5)
                continue
            try:
                self._handle(data, addr)
            except Exception:  # noqa: BLE001 - never let one bad packet kill discovery
                log.exception("Bad SSDP packet from %s", addr)

    def _handle(self, data: bytes, addr: tuple[str, int]) -> None:
        start_line, headers = parse_message(data)
        if not start_line.upper().startswith("M-SEARCH"):
            return
        if headers.get("MAN", "").strip('"') != "ssdp:discover":
            return
        targets = matching_targets(headers.get("ST", ""), self.device_uuid)
        if not targets:
            return
        local_ip = local_ip_for(addr[0])
        if not local_ip:
            return
        try:
            mx = max(1, min(int(headers.get("MX", "1")), 5))
        except ValueError:
            mx = 1
        location = self.location(local_ip)
        st = headers["ST"]
        log.debug("M-SEARCH %s from %s:%d -> %s", st, addr[0], addr[1], location)

        def reply():
            for nt, usn in targets:
                if self._sock is None:
                    return
                # For ssdp:all each reply carries the specific target as ST.
                st_value = nt if st == "ssdp:all" else st
                try:
                    self._sock.sendto(search_response(st_value, usn, location), addr)
                except OSError as exc:
                    log.debug("SSDP reply to %s failed: %s", addr, exc)

        timer = threading.Timer(random.uniform(0, min(mx, 2) * 0.5), reply)
        timer.daemon = True
        timer.start()

    def _announce_loop(self) -> None:
        self._send_notify(alive=True)
        if self._stop.wait(1.0):
            return
        self._send_notify(alive=True)  # UDP is lossy: say it twice at startup
        last_announce = time.monotonic()
        while not self._stop.wait(INTERFACE_CHECK_INTERVAL):
            if self._refresh_interfaces() or time.monotonic() - last_announce > ANNOUNCE_INTERVAL:
                self._send_notify(alive=True)
                last_announce = time.monotonic()

    def _send_notify(self, alive: bool) -> None:
        for iface in self._interfaces:
            try:
                with socket.socket(socket.AF_INET, socket.SOCK_DGRAM, socket.IPPROTO_UDP) as s:
                    s.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_IF, socket.inet_aton(iface.ip))
                    s.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_TTL, 2)
                    s.bind((iface.ip, 0))
                    location = self.location(iface.ip)
                    for nt, usn in notification_targets(self.device_uuid):
                        s.sendto(notify_message(nt, usn, location, alive), (SSDP_ADDR, SSDP_PORT))
            except OSError as exc:
                log.debug("NOTIFY on %s failed: %s", iface.ip, exc)
