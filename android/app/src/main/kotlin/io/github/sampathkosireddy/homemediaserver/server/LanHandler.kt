package io.github.sampathkosireddy.homemediaserver.server

import io.github.sampathkosireddy.homemediaserver.dlna.ConnectionManager
import io.github.sampathkosireddy.homemediaserver.dlna.ContentDirectory
import io.github.sampathkosireddy.homemediaserver.dlna.DLNA_FEATURES
import io.github.sampathkosireddy.homemediaserver.dlna.Descriptions
import io.github.sampathkosireddy.homemediaserver.dlna.Entry
import io.github.sampathkosireddy.homemediaserver.dlna.Ids
import io.github.sampathkosireddy.homemediaserver.dlna.Library
import io.github.sampathkosireddy.homemediaserver.dlna.MediaTypes
import io.github.sampathkosireddy.homemediaserver.dlna.NotFound
import io.github.sampathkosireddy.homemediaserver.dlna.OpenedFile
import io.github.sampathkosireddy.homemediaserver.dlna.RangeNotSatisfiable
import io.github.sampathkosireddy.homemediaserver.dlna.Soap
import io.github.sampathkosireddy.homemediaserver.dlna.SoapError
import io.github.sampathkosireddy.homemediaserver.dlna.SoapService
import io.github.sampathkosireddy.homemediaserver.dlna.parseRange
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.UUID

/** What the TV-facing server needs to know about the app. */
interface ServerInfo {
    val appName: String
    val version: String
    val friendlyName: String
    val deviceUuid: String
    val library: Library
    val updateId: Int
    fun icon(size: Int): ByteArray?
}

/** The routes the TV talks to: DLNA documents, Browse, and media files (as lan_app.py). */
class LanHandler(
    private val info: ServerInfo,
    private val streams: StreamRegistry,
    private val log: (String) -> Unit = {},
    /** Called when someone browses or plays (not for discovery), for the idle timer. */
    private val onActivity: () -> Unit = {},
) : HttpHandler {
    companion object {
        const val CHUNK_SIZE = 256 * 1024
    }

    private val services: Map<String, SoapService> = mapOf(
        "ContentDirectory" to ContentDirectory({ info.library }, { info.updateId }, log),
        "ConnectionManager" to ConnectionManager(MediaTypes.allMimeTypes()),
    )

    override fun handle(request: HttpRequest): HttpResponse {
        val path = request.path
        val method = request.method
        return when {
            path.startsWith("/media/") -> {
                if (method != "GET" && method != "HEAD") return notAllowed()
                onActivity()
                media(Ids.percentDecode(path.removePrefix("/media/")), request)
            }
            path.startsWith("/dlna/control/") -> {
                if (method != "POST") return notAllowed()
                onActivity()
                control(path.removePrefix("/dlna/control/"), request)
            }
            path.startsWith("/dlna/event/") -> events(request)
            method != "GET" && method != "HEAD" -> notAllowed()
            path == "/" -> HttpResponse.text(200, "${info.appName} is running as “${info.friendlyName}”.\n")
            path == Descriptions.DESCRIPTION_PATH ->
                HttpResponse.xml(200, Descriptions.device(info.friendlyName, info.deviceUuid, info.appName, info.version))
            path == Descriptions.CDS_SCPD_PATH -> HttpResponse.xml(200, Descriptions.CONTENT_DIRECTORY_SCPD)
            path == Descriptions.CMS_SCPD_PATH -> HttpResponse.xml(200, Descriptions.CONNECTION_MANAGER_SCPD)
            path.startsWith("/dlna/icon-") && path.endsWith(".png") -> {
                val size = path.removePrefix("/dlna/icon-").removeSuffix(".png").toIntOrNull()
                val png = size?.takeIf { it in Descriptions.ICON_SIZES }?.let(info::icon)
                if (png == null) notFound() else HttpResponse.bytes(200, png, "image/png")
            }
            else -> notFound()
        }
    }

    private fun baseUrl(request: HttpRequest): String =
        "http://" + (request.header("host")?.takeIf { it.isNotBlank() } ?: "${request.localIp}:${request.localPort}")

    private fun control(name: String, request: HttpRequest): HttpResponse {
        val service = services[name] ?: return notFound()
        return try {
            val (action, args) = Soap.parseRequest(request.body)
            val out = service.handle(action, args, baseUrl(request))
            HttpResponse.xml(200, Soap.responseEnvelope(service.serviceType, action, out), listOf("EXT" to ""))
        } catch (e: SoapError) {
            log("SOAP $name error ${e.code} ${e.description} from ${request.remoteIp}")
            HttpResponse.xml(500, Soap.faultEnvelope(e.code, e.description))
        }
    }

    /** We never change state on our own, so accept subscriptions without sending events. */
    private fun events(request: HttpRequest): HttpResponse = when (request.method) {
        "UNSUBSCRIBE" -> HttpResponse.empty(200)
        "SUBSCRIBE" -> HttpResponse.empty(200, listOf(
            "SID" to (request.header("sid") ?: "uuid:${UUID.randomUUID()}"),
            "TIMEOUT" to "Second-1800",
        ))
        else -> notAllowed()
    }

    private fun media(objectId: String, request: HttpRequest): HttpResponse {
        val entry = try {
            info.library.resolveFile(objectId)
        } catch (e: NotFound) {
            return notFound()
        }
        log("${request.method} $objectId range=${request.header("range") ?: "-"} from ${request.remoteIp} " +
            "(${request.header("user-agent") ?: "-"})")
        val file = try {
            info.library.open(entry)
        } catch (e: Exception) {
            log("Couldn't open ${entry.fileName}: $e")
            return notFound()
        }
        var handedOff = false
        try {
            val size = if (file.size >= 0) file.size else entry.size
            val headers = mutableListOf(
                "Content-Type" to (entry.mime ?: "application/octet-stream"),
                "Accept-Ranges" to "bytes",
                "Cache-Control" to "no-cache",
                "transferMode.dlna.org" to "Streaming",
                "contentFeatures.dlna.org" to DLNA_FEATURES,
            )
            val range = try {
                parseRange(request.header("range"), size)
            } catch (e: RangeNotSatisfiable) {
                headers += "Content-Range" to "bytes */$size"
                return HttpResponse.empty(416, headers)
            }
            val (start, end, status) = if (range != null) {
                headers += "Content-Range" to "bytes ${range.first}-${range.last}/$size"
                Triple(range.first, range.last, 206)
            } else {
                Triple(0L, size - 1, 200)
            }
            val length = maxOf(0L, end - start + 1)
            if (request.method == "HEAD" || length == 0L) {
                headers += "Content-Length" to length.toString()
                return HttpResponse.empty(status, headers)
            }
            val conn = streams.open(request.remoteIp, request.header("user-agent") ?: "", entry.fileName, size, start)
            handedOff = true
            return HttpResponse(status, headers, FileBody(file, start, length, streams, conn))
        } finally {
            if (!handedOff) file.close()
        }
    }

    private fun notFound() = HttpResponse.text(404, "Not found\n")
    private fun notAllowed() = HttpResponse.text(405, "Method not allowed\n")
}

/** Streams a byte range of a file, reporting progress; closes the file exactly once. */
class FileBody(
    private val file: OpenedFile,
    private val start: Long,
    override val length: Long,
    private val streams: StreamRegistry,
    private val conn: StreamRegistry.Connection,
) : io.github.sampathkosireddy.homemediaserver.server.Body {
    @Volatile private var remaining = length
    @Volatile private var closed = false

    override fun writeTo(out: OutputStream) {
        val buf = ByteArray(minOf(LanHandler.CHUNK_SIZE.toLong(), length).toInt())
        val bb = ByteBuffer.wrap(buf)
        var pos = start
        while (remaining > 0) {
            bb.clear()
            bb.limit(minOf(buf.size.toLong(), remaining).toInt())
            val n = file.channel.read(bb, pos)
            if (n <= 0) break
            out.write(buf, 0, n)
            pos += n
            remaining -= n
            streams.progress(conn, n)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        file.close()
        streams.close(conn, remaining <= 0)
    }
}
