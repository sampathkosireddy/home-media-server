"""SOAP control requests: ContentDirectory (Browse) and ConnectionManager."""

from __future__ import annotations

import logging
import xml.etree.ElementTree as ET
from typing import Callable
from xml.sax.saxutils import escape

from ..library import Library, NotFound
from . import CDS_TYPE, CMS_TYPE
from .didl import didl

log = logging.getLogger(__name__)

MAX_BODY = 64 * 1024


class SoapError(Exception):
    def __init__(self, code: int, description: str):
        super().__init__(f"{code} {description}")
        self.code = code
        self.description = description


def _local(tag: str) -> str:
    return tag.rsplit("}", 1)[-1]


def parse_request(body: bytes) -> tuple[str, dict[str, str]]:
    """Return (action name, {argument: value}) from a SOAP envelope."""
    if len(body) > MAX_BODY:
        raise SoapError(402, "Invalid Args")
    try:
        root = ET.fromstring(body)
    except ET.ParseError as exc:
        raise SoapError(401, "Invalid Action") from exc
    soap_body = next((el for el in root if _local(el.tag) == "Body"), None)
    if soap_body is None or len(soap_body) == 0:
        raise SoapError(401, "Invalid Action")
    action_el = soap_body[0]
    args = {_local(child.tag): (child.text or "") for child in action_el}
    return _local(action_el.tag), args


def response_envelope(service_type: str, action: str, out_args: list[tuple[str, str]]) -> str:
    args_xml = "".join(f"<{name}>{escape(value)}</{name}>" for name, value in out_args)
    return (
        '<?xml version="1.0" encoding="utf-8"?>'
        '<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" '
        's:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>'
        f'<u:{action}Response xmlns:u="{service_type}">{args_xml}</u:{action}Response>'
        "</s:Body></s:Envelope>"
    )


def fault_envelope(code: int, description: str) -> str:
    return (
        '<?xml version="1.0" encoding="utf-8"?>'
        '<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" '
        's:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><s:Fault>'
        "<faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail>"
        '<UPnPError xmlns="urn:schemas-upnp-org:control-1-0">'
        f"<errorCode>{code}</errorCode><errorDescription>{escape(description)}</errorDescription>"
        "</UPnPError></detail></s:Fault></s:Body></s:Envelope>"
    )


def _uint(args: dict[str, str], name: str, default: int = 0) -> int:
    raw = args.get(name, "").strip()
    if not raw:
        return default
    try:
        value = int(raw)
    except ValueError as exc:
        raise SoapError(402, "Invalid Args") from exc
    if value < 0:
        raise SoapError(402, "Invalid Args")
    return value


class ContentDirectory:
    service_type = CDS_TYPE

    def __init__(self, get_library: Callable[[], Library], get_update_id: Callable[[], int]):
        self._get_library = get_library
        self._get_update_id = get_update_id

    def handle(self, action: str, args: dict[str, str], base_url: str) -> list[tuple[str, str]]:
        if action == "Browse":
            return self._browse(args, base_url)
        if action == "GetSearchCapabilities":
            return [("SearchCaps", "")]
        if action == "GetSortCapabilities":
            return [("SortCaps", "")]
        if action == "GetSystemUpdateID":
            return [("Id", str(self._get_update_id()))]
        raise SoapError(401, "Invalid Action")

    def _browse(self, args: dict[str, str], base_url: str) -> list[tuple[str, str]]:
        object_id = args.get("ObjectID", "0") or "0"
        flag = args.get("BrowseFlag", "")
        start = _uint(args, "StartingIndex")
        count = _uint(args, "RequestedCount")
        library = self._get_library()
        try:
            if flag == "BrowseMetadata":
                entries = [library.entry(object_id)]
                total = 1
            elif flag == "BrowseDirectChildren":
                children = library.children(object_id)
                total = len(children)
                entries = children[start:start + count] if count else children[start:]
            else:
                raise SoapError(402, "Invalid Args")
        except NotFound as exc:
            log.info("Browse %s %r -> no such object", flag, object_id)
            raise SoapError(701, "No such object") from exc
        log.info("Browse %s %s -> %d of %d", flag, object_id, len(entries), total)
        return [
            ("Result", didl(entries, base_url)),
            ("NumberReturned", str(len(entries))),
            ("TotalMatches", str(total)),
            ("UpdateID", str(self._get_update_id())),
        ]


class ConnectionManager:
    service_type = CMS_TYPE

    def __init__(self, mime_types: list[str]):
        self._source = ",".join(f"http-get:*:{m}:*" for m in mime_types)

    def handle(self, action: str, args: dict[str, str], base_url: str) -> list[tuple[str, str]]:
        if action == "GetProtocolInfo":
            return [("Source", self._source), ("Sink", "")]
        if action == "GetCurrentConnectionIDs":
            return [("ConnectionIDs", "0")]
        if action == "GetCurrentConnectionInfo":
            return [
                ("RcsID", "-1"), ("AVTransportID", "-1"), ("ProtocolInfo", ""),
                ("PeerConnectionManager", ""), ("PeerConnectionID", "-1"),
                ("Direction", "Output"), ("Status", "OK"),
            ]
        raise SoapError(401, "Invalid Action")
