"""The device description and service (SCPD) documents players fetch after discovery."""

from __future__ import annotations

from xml.sax.saxutils import escape

from .. import APP_NAME, __version__
from . import CDS_TYPE, CMS_TYPE, DEVICE_TYPE

DESCRIPTION_PATH = "/dlna/description.xml"
CDS_SCPD_PATH = "/dlna/ContentDirectory.xml"
CMS_SCPD_PATH = "/dlna/ConnectionManager.xml"
CDS_CONTROL_PATH = "/dlna/control/ContentDirectory"
CMS_CONTROL_PATH = "/dlna/control/ConnectionManager"
CDS_EVENT_PATH = "/dlna/event/ContentDirectory"
CMS_EVENT_PATH = "/dlna/event/ConnectionManager"
ICON_SIZES = (120, 48)


def device_description(friendly_name: str, device_uuid: str) -> str:
    icons = "".join(
        f"<icon><mimetype>image/png</mimetype><width>{s}</width><height>{s}</height>"
        f"<depth>32</depth><url>/dlna/icon-{s}.png</url></icon>"
        for s in ICON_SIZES
    )
    return f"""<?xml version="1.0" encoding="utf-8"?>
<root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:dlna="urn:schemas-dlna-org:device-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <device>
    <deviceType>{DEVICE_TYPE}</deviceType>
    <friendlyName>{escape(friendly_name)}</friendlyName>
    <manufacturer>{APP_NAME}</manufacturer>
    <modelDescription>Shares folders from this computer</modelDescription>
    <modelName>{APP_NAME}</modelName>
    <modelNumber>{__version__}</modelNumber>
    <UDN>uuid:{device_uuid}</UDN>
    <dlna:X_DLNADOC>DMS-1.50</dlna:X_DLNADOC>
    <presentationURL>/</presentationURL>
    <iconList>{icons}</iconList>
    <serviceList>
      <service>
        <serviceType>{CDS_TYPE}</serviceType>
        <serviceId>urn:upnp-org:serviceId:ContentDirectory</serviceId>
        <SCPDURL>{CDS_SCPD_PATH}</SCPDURL>
        <controlURL>{CDS_CONTROL_PATH}</controlURL>
        <eventSubURL>{CDS_EVENT_PATH}</eventSubURL>
      </service>
      <service>
        <serviceType>{CMS_TYPE}</serviceType>
        <serviceId>urn:upnp-org:serviceId:ConnectionManager</serviceId>
        <SCPDURL>{CMS_SCPD_PATH}</SCPDURL>
        <controlURL>{CMS_CONTROL_PATH}</controlURL>
        <eventSubURL>{CMS_EVENT_PATH}</eventSubURL>
      </service>
    </serviceList>
  </device>
</root>
"""


def _scpd(actions: dict[str, list[tuple[str, str, str]]],
          variables: list[tuple[str, str, bool, tuple[str, ...]]]) -> str:
    action_xml = []
    for name, args in actions.items():
        arg_xml = "".join(
            f"<argument><name>{a}</name><direction>{d}</direction>"
            f"<relatedStateVariable>{v}</relatedStateVariable></argument>"
            for a, d, v in args
        )
        action_xml.append(f"<action><name>{name}</name><argumentList>{arg_xml}</argumentList></action>")
    var_xml = []
    for name, dtype, events, allowed in variables:
        allowed_xml = ""
        if allowed:
            allowed_xml = "<allowedValueList>" + "".join(
                f"<allowedValue>{v}</allowedValue>" for v in allowed) + "</allowedValueList>"
        var_xml.append(
            f'<stateVariable sendEvents="{"yes" if events else "no"}"><name>{name}</name>'
            f"<dataType>{dtype}</dataType>{allowed_xml}</stateVariable>"
        )
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<scpd xmlns="urn:schemas-upnp-org:service-1-0">'
        "<specVersion><major>1</major><minor>0</minor></specVersion>"
        f"<actionList>{''.join(action_xml)}</actionList>"
        f"<serviceStateTable>{''.join(var_xml)}</serviceStateTable>"
        "</scpd>\n"
    )


CONTENT_DIRECTORY_SCPD = _scpd(
    {
        "Browse": [
            ("ObjectID", "in", "A_ARG_TYPE_ObjectID"),
            ("BrowseFlag", "in", "A_ARG_TYPE_BrowseFlag"),
            ("Filter", "in", "A_ARG_TYPE_Filter"),
            ("StartingIndex", "in", "A_ARG_TYPE_Index"),
            ("RequestedCount", "in", "A_ARG_TYPE_Count"),
            ("SortCriteria", "in", "A_ARG_TYPE_SortCriteria"),
            ("Result", "out", "A_ARG_TYPE_Result"),
            ("NumberReturned", "out", "A_ARG_TYPE_Count"),
            ("TotalMatches", "out", "A_ARG_TYPE_Count"),
            ("UpdateID", "out", "A_ARG_TYPE_UpdateID"),
        ],
        "GetSearchCapabilities": [("SearchCaps", "out", "SearchCapabilities")],
        "GetSortCapabilities": [("SortCaps", "out", "SortCapabilities")],
        "GetSystemUpdateID": [("Id", "out", "SystemUpdateID")],
    },
    [
        ("A_ARG_TYPE_ObjectID", "string", False, ()),
        ("A_ARG_TYPE_Result", "string", False, ()),
        ("A_ARG_TYPE_BrowseFlag", "string", False, ("BrowseMetadata", "BrowseDirectChildren")),
        ("A_ARG_TYPE_Filter", "string", False, ()),
        ("A_ARG_TYPE_SortCriteria", "string", False, ()),
        ("A_ARG_TYPE_Index", "ui4", False, ()),
        ("A_ARG_TYPE_Count", "ui4", False, ()),
        ("A_ARG_TYPE_UpdateID", "ui4", False, ()),
        ("SearchCapabilities", "string", False, ()),
        ("SortCapabilities", "string", False, ()),
        ("SystemUpdateID", "ui4", True, ()),
    ],
)

CONNECTION_MANAGER_SCPD = _scpd(
    {
        "GetProtocolInfo": [
            ("Source", "out", "SourceProtocolInfo"),
            ("Sink", "out", "SinkProtocolInfo"),
        ],
        "GetCurrentConnectionIDs": [("ConnectionIDs", "out", "CurrentConnectionIDs")],
        "GetCurrentConnectionInfo": [
            ("ConnectionID", "in", "A_ARG_TYPE_ConnectionID"),
            ("RcsID", "out", "A_ARG_TYPE_RcsID"),
            ("AVTransportID", "out", "A_ARG_TYPE_AVTransportID"),
            ("ProtocolInfo", "out", "A_ARG_TYPE_ProtocolInfo"),
            ("PeerConnectionManager", "out", "A_ARG_TYPE_ConnectionManager"),
            ("PeerConnectionID", "out", "A_ARG_TYPE_ConnectionID"),
            ("Direction", "out", "A_ARG_TYPE_Direction"),
            ("Status", "out", "A_ARG_TYPE_ConnectionStatus"),
        ],
    },
    [
        ("SourceProtocolInfo", "string", True, ()),
        ("SinkProtocolInfo", "string", True, ()),
        ("CurrentConnectionIDs", "string", True, ()),
        ("A_ARG_TYPE_ConnectionStatus", "string", False,
         ("OK", "ContentFormatMismatch", "InsufficientBandwidth", "UnreliableChannel", "Unknown")),
        ("A_ARG_TYPE_ConnectionManager", "string", False, ()),
        ("A_ARG_TYPE_Direction", "string", False, ("Input", "Output")),
        ("A_ARG_TYPE_ProtocolInfo", "string", False, ()),
        ("A_ARG_TYPE_ConnectionID", "i4", False, ()),
        ("A_ARG_TYPE_AVTransportID", "i4", False, ()),
        ("A_ARG_TYPE_RcsID", "i4", False, ()),
    ],
)
