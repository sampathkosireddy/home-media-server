package io.github.sampathkosireddy.homemediaserver.dlna

import org.w3c.dom.Element
import org.w3c.dom.Node as DomNode
import javax.xml.parsers.DocumentBuilderFactory

const val DEVICE_TYPE = "urn:schemas-upnp-org:device:MediaServer:1"
const val CDS_TYPE = "urn:schemas-upnp-org:service:ContentDirectory:1"
const val CMS_TYPE = "urn:schemas-upnp-org:service:ConnectionManager:1"

class SoapError(val code: Int, val description: String) : Exception("$code $description")

/** SOAP control requests: ContentDirectory (Browse) and ConnectionManager. */
object Soap {
    const val MAX_BODY = 64 * 1024

    private val factory: DocumentBuilderFactory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
        // Refuse DTDs where the parser supports it (blocks XML entity tricks).
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }

    /** (action name, {argument: value}) from a SOAP envelope. */
    fun parseRequest(body: ByteArray): Pair<String, Map<String, String>> {
        if (body.size > MAX_BODY) throw SoapError(402, "Invalid Args")
        val doc = try {
            synchronized(factory) { factory.newDocumentBuilder() }.parse(body.inputStream())
        } catch (e: Exception) {
            throw SoapError(401, "Invalid Action")
        }
        val envelope = doc.documentElement ?: throw SoapError(401, "Invalid Action")
        val soapBody = envelope.childElements().firstOrNull { localName(it) == "Body" }
            ?: throw SoapError(401, "Invalid Action")
        val action = soapBody.childElements().firstOrNull() ?: throw SoapError(401, "Invalid Action")
        val args = action.childElements().associate { localName(it) to (it.textContent ?: "") }
        return localName(action) to args
    }

    fun responseEnvelope(serviceType: String, action: String, outArgs: List<Pair<String, String>>): String {
        val args = outArgs.joinToString("") { (name, value) -> "<$name>${xmlEscape(value)}</$name>" }
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>" +
            "<u:${action}Response xmlns:u=\"$serviceType\">$args</u:${action}Response>" +
            "</s:Body></s:Envelope>"
    }

    fun faultEnvelope(code: Int, description: String): String =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><s:Fault>" +
            "<faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail>" +
            "<UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\">" +
            "<errorCode>$code</errorCode><errorDescription>${xmlEscape(description)}</errorDescription>" +
            "</UPnPError></detail></s:Fault></s:Body></s:Envelope>"

    private fun localName(el: Element): String = el.localName ?: el.tagName.substringAfter(':')

    private fun Element.childElements(): List<Element> {
        val out = mutableListOf<Element>()
        val nodes = childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n.nodeType == DomNode.ELEMENT_NODE) out += n as Element
        }
        return out
    }
}

interface SoapService {
    val serviceType: String
    fun handle(action: String, args: Map<String, String>, baseUrl: String): List<Pair<String, String>>
}

class ContentDirectory(
    private val library: () -> Library,
    private val updateId: () -> Int,
    private val log: (String) -> Unit = {},
) : SoapService {
    override val serviceType = CDS_TYPE

    override fun handle(action: String, args: Map<String, String>, baseUrl: String): List<Pair<String, String>> =
        when (action) {
            "Browse" -> browse(args, baseUrl)
            "GetSearchCapabilities" -> listOf("SearchCaps" to "")
            "GetSortCapabilities" -> listOf("SortCaps" to "")
            "GetSystemUpdateID" -> listOf("Id" to updateId().toString())
            else -> throw SoapError(401, "Invalid Action")
        }

    private fun browse(args: Map<String, String>, baseUrl: String): List<Pair<String, String>> {
        val objectId = args["ObjectID"].takeUnless { it.isNullOrEmpty() } ?: Ids.ROOT
        val flag = args["BrowseFlag"] ?: ""
        val start = uint(args, "StartingIndex")
        val count = uint(args, "RequestedCount")
        val lib = library()
        val (entries, total) = try {
            when (flag) {
                "BrowseMetadata" -> listOf(lib.entry(objectId)) to 1
                "BrowseDirectChildren" -> {
                    val children = lib.children(objectId)
                    val from = minOf(start, children.size.toLong()).toInt()
                    val to = if (count == 0L) children.size else minOf(children.size.toLong(), from + count).toInt()
                    children.subList(from, to) to children.size
                }
                else -> throw SoapError(402, "Invalid Args")
            }
        } catch (e: NotFound) {
            log("Browse $flag '$objectId' -> no such object")
            throw SoapError(701, "No such object")
        }
        log("Browse $flag $objectId -> ${entries.size} of $total")
        return listOf(
            "Result" to Didl.document(entries, baseUrl),
            "NumberReturned" to entries.size.toString(),
            "TotalMatches" to total.toString(),
            "UpdateID" to updateId().toString(),
        )
    }

    private fun uint(args: Map<String, String>, name: String): Long {
        val raw = args[name]?.trim().orEmpty()
        if (raw.isEmpty()) return 0
        val value = raw.toLongOrNull() ?: throw SoapError(402, "Invalid Args")
        if (value < 0) throw SoapError(402, "Invalid Args")
        return value
    }
}

class ConnectionManager(mimeTypes: List<String>) : SoapService {
    override val serviceType = CMS_TYPE
    private val source = mimeTypes.joinToString(",") { "http-get:*:$it:*" }

    override fun handle(action: String, args: Map<String, String>, baseUrl: String): List<Pair<String, String>> =
        when (action) {
            "GetProtocolInfo" -> listOf("Source" to source, "Sink" to "")
            "GetCurrentConnectionIDs" -> listOf("ConnectionIDs" to "0")
            "GetCurrentConnectionInfo" -> listOf(
                "RcsID" to "-1", "AVTransportID" to "-1", "ProtocolInfo" to "",
                "PeerConnectionManager" to "", "PeerConnectionID" to "-1",
                "Direction" to "Output", "Status" to "OK",
            )
            else -> throw SoapError(401, "Invalid Action")
        }
}
