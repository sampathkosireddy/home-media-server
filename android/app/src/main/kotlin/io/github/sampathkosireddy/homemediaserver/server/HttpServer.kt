package io.github.sampathkosireddy.homemediaserver.server

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class HttpRequest(
    val method: String,
    /** The raw path, still percent-encoded, without the query string. */
    val path: String,
    /** Lower-case header names. */
    val headers: Map<String, String>,
    val body: ByteArray,
    val remoteIp: String,
    val localIp: String,
    val localPort: Int,
) {
    fun header(name: String): String? = headers[name.lowercase()]
}

/** A response body. The server always calls [close], even if the client left early. */
interface Body : Closeable {
    val length: Long
    fun writeTo(out: OutputStream)
    override fun close() {}
}

class BytesBody(private val bytes: ByteArray) : Body {
    override val length: Long get() = bytes.size.toLong()
    override fun writeTo(out: OutputStream) = out.write(bytes)
}

class HttpResponse(
    val status: Int,
    val headers: List<Pair<String, String>> = emptyList(),
    val body: Body = BytesBody(ByteArray(0)),
) {
    companion object {
        fun text(status: Int, text: String, type: String = "text/plain; charset=utf-8", headers: List<Pair<String, String>> = emptyList()) =
            HttpResponse(status, listOf("Content-Type" to type) + headers, BytesBody(text.toByteArray(Charsets.UTF_8)))

        fun xml(status: Int, xml: String, headers: List<Pair<String, String>> = emptyList()) =
            text(status, xml, "text/xml; charset=\"utf-8\"", headers)

        fun bytes(status: Int, bytes: ByteArray, type: String) =
            HttpResponse(status, listOf("Content-Type" to type), BytesBody(bytes))

        fun empty(status: Int, headers: List<Pair<String, String>> = emptyList()) = HttpResponse(status, headers)
    }
}

fun interface HttpHandler {
    fun handle(request: HttpRequest): HttpResponse
}

private class BadRequest(val status: Int) : Exception()

/**
 * A small HTTP/1.1 server: one request per connection ("Connection: close"),
 * a pool of worker threads, and bodies streamed straight from files.
 */
class HttpServer(
    private val handler: HttpHandler,
    private val maxThreads: Int = 24,
    private val serverHeader: String = "HomeMediaServer",
    private val log: (String) -> Unit = {},
) {
    companion object {
        const val MAX_HEAD = 16 * 1024
        const val MAX_BODY = 64 * 1024
        const val READ_TIMEOUT_MS = 15_000
    }

    @Volatile private var server: ServerSocket? = null
    private var pool: ExecutorService? = null
    private var acceptThread: Thread? = null
    private val open: MutableSet<Socket> = Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())

    val port: Int get() = server?.localPort ?: -1

    /** Listen on [port] (0 for any free port) on all interfaces; returns the port in use. */
    @Synchronized
    fun start(port: Int, bind: InetAddress? = null): Int {
        check(server == null) { "already started" }
        val ss = ServerSocket()
        ss.reuseAddress = true
        ss.bind(InetSocketAddress(bind, port), 64)
        server = ss
        val counter = AtomicInteger()
        pool = ThreadPoolExecutor(maxThreads, maxThreads, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
            Thread(r, "http-${counter.incrementAndGet()}").apply { isDaemon = true }
        }.apply { allowCoreThreadTimeOut(true) }
        acceptThread = Thread({ acceptLoop(ss) }, "http-accept").apply { isDaemon = true; start() }
        return ss.localPort
    }

    @Synchronized
    fun stop() {
        val ss = server ?: return
        server = null
        runCatching { ss.close() }
        open.toList().forEach { runCatching { it.close() } }  // ends any streams in progress
        acceptThread?.join(2000)
        pool?.shutdownNow()
        pool = null
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (!ss.isClosed) {
            val sock = try {
                ss.accept()
            } catch (e: IOException) {
                break
            }
            val p = pool
            if (p == null) {
                runCatching { sock.close() }
                break
            }
            try {
                p.execute { serve(sock) }
            } catch (e: Exception) {
                runCatching { sock.close() }
            }
        }
    }

    private fun serve(sock: Socket) {
        open += sock
        try {
            sock.soTimeout = READ_TIMEOUT_MS
            sock.tcpNoDelay = true
            val input = BufferedInputStream(sock.getInputStream(), 16 * 1024)
            val out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)
            val request = try {
                readRequest(input, sock) ?: return
            } catch (e: BadRequest) {
                writeResponse(out, "GET", HttpResponse.text(e.status, "Bad request\n"))
                return
            }
            val response = try {
                handler.handle(request)
            } catch (e: Exception) {
                log("Error handling ${request.method} ${request.path}: $e")
                HttpResponse.text(500, "Internal error\n")
            }
            writeResponse(out, request.method, response)
        } catch (e: IOException) {
            // The client went away; nothing to do.
        } finally {
            open -= sock
            runCatching { sock.close() }
        }
    }

    private fun readRequest(input: InputStream, sock: Socket): HttpRequest? {
        val head = readHead(input) ?: return null
        val lines = head.split("\r\n").let { if (it.size == 1) head.split("\n") else it }
        val parts = lines.first().split(' ').filter { it.isNotEmpty() }
        if (parts.size != 3 || !parts[2].startsWith("HTTP/")) throw BadRequest(400)
        val method = parts[0].uppercase()
        var target = parts[1]
        if (target.startsWith("http://", ignoreCase = true)) {
            target = "/" + target.substringAfter("://").substringAfter('/', "")
        }
        val path = target.substringBefore('?')
        val headers = linkedMapOf<String, String>()
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val name = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            headers[name] = headers[name]?.let { "$it, $value" } ?: value
        }
        if (headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) throw BadRequest(411)
        val length = headers["content-length"]?.trim()?.let { it.toLongOrNull() ?: throw BadRequest(400) } ?: 0L
        if (length < 0 || length > MAX_BODY) throw BadRequest(413)
        // Always read the whole body: closing with unread data makes the OS reset
        // the connection, which can wipe out our reply before the client reads it.
        val body = readExactly(input, length.toInt())
        return HttpRequest(
            method, path, headers, body,
            remoteIp = sock.inetAddress?.hostAddress ?: "?",
            localIp = sock.localAddress?.hostAddress ?: "",
            localPort = sock.localPort,
        )
    }

    /** The request line and headers, or null if the client closed without sending any. */
    private fun readHead(input: InputStream): String? {
        val buf = ByteArrayOutputStream(1024)
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b < 0) {
                if (buf.size() == 0) return null
                throw BadRequest(400)
            }
            buf.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A || (last4 and 0xFFFF) == 0x0A0A) break
            if (buf.size() > MAX_HEAD) throw BadRequest(431)
        }
        // UTF-8, so a player that sends raw (unescaped) non-ASCII paths still works.
        return buf.toString(Charsets.UTF_8.name()).trimEnd()
    }

    private fun readExactly(input: InputStream, n: Int): ByteArray {
        val out = ByteArray(n)
        var read = 0
        while (read < n) {
            val r = input.read(out, read, n - read)
            if (r < 0) throw BadRequest(400)
            read += r
        }
        return out
    }

    private fun writeResponse(out: OutputStream, method: String, response: HttpResponse) {
        response.body.use { body ->
            val head = StringBuilder()
            head.append("HTTP/1.1 ").append(response.status).append(' ').append(reason(response.status)).append("\r\n")
            val names = response.headers.map { it.first.lowercase() }.toSet()
            for ((name, value) in response.headers) head.append(name).append(": ").append(value).append("\r\n")
            if ("content-length" !in names) head.append("Content-Length: ").append(body.length).append("\r\n")
            if ("server" !in names) head.append("Server: ").append(serverHeader).append("\r\n")
            head.append("Connection: close\r\n\r\n")
            out.write(head.toString().toByteArray(Charsets.UTF_8))
            if (method != "HEAD") body.writeTo(out)
            out.flush()
        }
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        206 -> "Partial Content"
        400 -> "Bad Request"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        411 -> "Length Required"
        412 -> "Precondition Failed"
        413 -> "Payload Too Large"
        416 -> "Range Not Satisfiable"
        431 -> "Request Header Fields Too Large"
        500 -> "Internal Server Error"
        else -> "Status"
    }
}
