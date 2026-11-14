"""DIDL-Lite: the XML format a Browse result uses to describe folders and files."""

from __future__ import annotations

from urllib.parse import quote
from xml.sax.saxutils import escape, quoteattr

from ..library import Entry
from ..media import protocol_info

DIDL_OPEN = (
    '<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" '
    'xmlns:dc="http://purl.org/dc/elements/1.1/" '
    'xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" '
    'xmlns:dlna="urn:schemas-dlna-org:metadata-1-0/">'
)
DIDL_CLOSE = "</DIDL-Lite>"

ITEM_CLASSES = {
    "video": "object.item.videoItem",
    "audio": "object.item.audioItem.musicTrack",
    "image": "object.item.imageItem.photo",
}


def media_url(base_url: str, entry: Entry) -> str:
    """Path-style URL ending in the real file name, so players can see the extension."""
    return f"{base_url}/media/{quote(entry.media_path)}"


def entry_xml(entry: Entry, base_url: str) -> str:
    oid, pid = quoteattr(entry.object_id), quoteattr(entry.parent_id)
    title = escape(entry.title)
    if entry.is_dir:
        return (
            f'<container id={oid} parentID={pid} restricted="1" searchable="0" '
            f'childCount="{entry.child_count}"><dc:title>{title}</dc:title>'
            f"<upnp:class>object.container.storageFolder</upnp:class></container>"
        )
    url = escape(media_url(base_url, entry))
    return (
        f'<item id={oid} parentID={pid} restricted="1"><dc:title>{title}</dc:title>'
        f"<upnp:class>{ITEM_CLASSES[entry.kind]}</upnp:class>"
        f'<res protocolInfo={quoteattr(protocol_info(entry.mime))} size="{entry.size}">{url}</res>'
        f"</item>"
    )


def didl(entries: list[Entry], base_url: str) -> str:
    return DIDL_OPEN + "".join(entry_xml(e, base_url) for e in entries) + DIDL_CLOSE
