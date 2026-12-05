package io.github.sampathkosireddy.homemediaserver.dlna

/** The device description and service (SCPD) documents players fetch after discovery. */
object Descriptions {
    const val DESCRIPTION_PATH = "/dlna/description.xml"
    const val CDS_SCPD_PATH = "/dlna/ContentDirectory.xml"
    const val CMS_SCPD_PATH = "/dlna/ConnectionManager.xml"
    const val CDS_CONTROL_PATH = "/dlna/control/ContentDirectory"
    const val CMS_CONTROL_PATH = "/dlna/control/ConnectionManager"
    const val CDS_EVENT_PATH = "/dlna/event/ContentDirectory"
    const val CMS_EVENT_PATH = "/dlna/event/ConnectionManager"
    val ICON_SIZES = listOf(120, 48)

    fun device(friendlyName: String, deviceUuid: String, appName: String, version: String): String {
        val icons = ICON_SIZES.joinToString("") { s ->
            "<icon><mimetype>image/png</mimetype><width>$s</width><height>$s</height>" +
                "<depth>32</depth><url>/dlna/icon-$s.png</url></icon>"
        }
        return """<?xml version="1.0" encoding="utf-8"?>
<root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:dlna="urn:schemas-dlna-org:device-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <device>
    <deviceType>$DEVICE_TYPE</deviceType>
    <friendlyName>${xmlEscape(friendlyName)}</friendlyName>
    <manufacturer>${xmlEscape(appName)}</manufacturer>
    <modelDescription>Shares folders from this phone</modelDescription>
    <modelName>${xmlEscape(appName)}</modelName>
    <modelNumber>${xmlEscape(version)}</modelNumber>
    <UDN>uuid:$deviceUuid</UDN>
    <dlna:X_DLNADOC>DMS-1.50</dlna:X_DLNADOC>
    <presentationURL>/</presentationURL>
    <iconList>$icons</iconList>
    <serviceList>
      <service>
        <serviceType>$CDS_TYPE</serviceType>
        <serviceId>urn:upnp-org:serviceId:ContentDirectory</serviceId>
        <SCPDURL>$CDS_SCPD_PATH</SCPDURL>
        <controlURL>$CDS_CONTROL_PATH</controlURL>
        <eventSubURL>$CDS_EVENT_PATH</eventSubURL>
      </service>
      <service>
        <serviceType>$CMS_TYPE</serviceType>
        <serviceId>urn:upnp-org:serviceId:ConnectionManager</serviceId>
        <SCPDURL>$CMS_SCPD_PATH</SCPDURL>
        <controlURL>$CMS_CONTROL_PATH</controlURL>
        <eventSubURL>$CMS_EVENT_PATH</eventSubURL>
      </service>
    </serviceList>
  </device>
</root>
"""
    }

    private class Var(val name: String, val type: String, val events: Boolean = false, val allowed: List<String> = emptyList())

    private fun scpd(actions: Map<String, List<Triple<String, String, String>>>, vars: List<Var>): String {
        val actionXml = actions.entries.joinToString("") { (name, args) ->
            val argXml = args.joinToString("") { (a, d, v) ->
                "<argument><name>$a</name><direction>$d</direction>" +
                    "<relatedStateVariable>$v</relatedStateVariable></argument>"
            }
            "<action><name>$name</name><argumentList>$argXml</argumentList></action>"
        }
        val varXml = vars.joinToString("") { v ->
            val allowed = if (v.allowed.isEmpty()) "" else
                "<allowedValueList>" + v.allowed.joinToString("") { "<allowedValue>$it</allowedValue>" } +
                    "</allowedValueList>"
            "<stateVariable sendEvents=\"${if (v.events) "yes" else "no"}\"><name>${v.name}</name>" +
                "<dataType>${v.type}</dataType>$allowed</stateVariable>"
        }
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
            "<scpd xmlns=\"urn:schemas-upnp-org:service-1-0\">" +
            "<specVersion><major>1</major><minor>0</minor></specVersion>" +
            "<actionList>$actionXml</actionList>" +
            "<serviceStateTable>$varXml</serviceStateTable>" +
            "</scpd>\n"
    }

    val CONTENT_DIRECTORY_SCPD: String = scpd(
        linkedMapOf(
            "Browse" to listOf(
                Triple("ObjectID", "in", "A_ARG_TYPE_ObjectID"),
                Triple("BrowseFlag", "in", "A_ARG_TYPE_BrowseFlag"),
                Triple("Filter", "in", "A_ARG_TYPE_Filter"),
                Triple("StartingIndex", "in", "A_ARG_TYPE_Index"),
                Triple("RequestedCount", "in", "A_ARG_TYPE_Count"),
                Triple("SortCriteria", "in", "A_ARG_TYPE_SortCriteria"),
                Triple("Result", "out", "A_ARG_TYPE_Result"),
                Triple("NumberReturned", "out", "A_ARG_TYPE_Count"),
                Triple("TotalMatches", "out", "A_ARG_TYPE_Count"),
                Triple("UpdateID", "out", "A_ARG_TYPE_UpdateID"),
            ),
            "GetSearchCapabilities" to listOf(Triple("SearchCaps", "out", "SearchCapabilities")),
            "GetSortCapabilities" to listOf(Triple("SortCaps", "out", "SortCapabilities")),
            "GetSystemUpdateID" to listOf(Triple("Id", "out", "SystemUpdateID")),
        ),
        listOf(
            Var("A_ARG_TYPE_ObjectID", "string"),
            Var("A_ARG_TYPE_Result", "string"),
            Var("A_ARG_TYPE_BrowseFlag", "string", allowed = listOf("BrowseMetadata", "BrowseDirectChildren")),
            Var("A_ARG_TYPE_Filter", "string"),
            Var("A_ARG_TYPE_SortCriteria", "string"),
            Var("A_ARG_TYPE_Index", "ui4"),
            Var("A_ARG_TYPE_Count", "ui4"),
            Var("A_ARG_TYPE_UpdateID", "ui4"),
            Var("SearchCapabilities", "string"),
            Var("SortCapabilities", "string"),
            Var("SystemUpdateID", "ui4", events = true),
        ),
    )

    val CONNECTION_MANAGER_SCPD: String = scpd(
        linkedMapOf(
            "GetProtocolInfo" to listOf(
                Triple("Source", "out", "SourceProtocolInfo"),
                Triple("Sink", "out", "SinkProtocolInfo"),
            ),
            "GetCurrentConnectionIDs" to listOf(Triple("ConnectionIDs", "out", "CurrentConnectionIDs")),
            "GetCurrentConnectionInfo" to listOf(
                Triple("ConnectionID", "in", "A_ARG_TYPE_ConnectionID"),
                Triple("RcsID", "out", "A_ARG_TYPE_RcsID"),
                Triple("AVTransportID", "out", "A_ARG_TYPE_AVTransportID"),
                Triple("ProtocolInfo", "out", "A_ARG_TYPE_ProtocolInfo"),
                Triple("PeerConnectionManager", "out", "A_ARG_TYPE_ConnectionManager"),
                Triple("PeerConnectionID", "out", "A_ARG_TYPE_ConnectionID"),
                Triple("Direction", "out", "A_ARG_TYPE_Direction"),
                Triple("Status", "out", "A_ARG_TYPE_ConnectionStatus"),
            ),
        ),
        listOf(
            Var("SourceProtocolInfo", "string", events = true),
            Var("SinkProtocolInfo", "string", events = true),
            Var("CurrentConnectionIDs", "string", events = true),
            Var("A_ARG_TYPE_ConnectionStatus", "string",
                allowed = listOf("OK", "ContentFormatMismatch", "InsufficientBandwidth", "UnreliableChannel", "Unknown")),
            Var("A_ARG_TYPE_ConnectionManager", "string"),
            Var("A_ARG_TYPE_Direction", "string", allowed = listOf("Input", "Output")),
            Var("A_ARG_TYPE_ProtocolInfo", "string"),
            Var("A_ARG_TYPE_ConnectionID", "i4"),
            Var("A_ARG_TYPE_AVTransportID", "i4"),
            Var("A_ARG_TYPE_RcsID", "i4"),
        ),
    )
}
