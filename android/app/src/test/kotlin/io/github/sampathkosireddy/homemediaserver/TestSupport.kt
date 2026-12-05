package io.github.sampathkosireddy.homemediaserver

import io.github.sampathkosireddy.homemediaserver.dlna.Node
import io.github.sampathkosireddy.homemediaserver.dlna.NotFound
import io.github.sampathkosireddy.homemediaserver.dlna.OpenedFile
import io.github.sampathkosireddy.homemediaserver.dlna.Root
import io.github.sampathkosireddy.homemediaserver.dlna.Storage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder

/** Plain files standing in for Android's folder access, for tests on the PC. */
class FileStorage : Storage {
    private fun file(root: Root, parts: List<String>): File? {
        val base = File(root.key).canonicalFile
        val target = File(base, parts.joinToString(File.separator)).canonicalFile
        val inside = target == base || target.path.startsWith(base.path + File.separator)
        return target.takeIf { inside && it.exists() }
    }

    override fun stat(root: Root, parts: List<String>): Node? =
        file(root, parts)?.let { Node(it.name, it.isDirectory, if (it.isFile) it.length() else 0) }

    override fun list(root: Root, parts: List<String>): List<Node>? =
        file(root, parts)?.takeIf { it.isDirectory }?.listFiles()?.map {
            Node(it.name, it.isDirectory, if (it.isFile) it.length() else 0)
        }

    override fun open(root: Root, parts: List<String>): OpenedFile {
        val f = file(root, parts)?.takeIf { it.isFile } ?: throw NotFound(parts.joinToString("/"))
        val raf = RandomAccessFile(f, "r")
        return OpenedFile(raf.length(), raf.channel, raf)
    }
}

val TRICKY_NAMES = listOf(
    "Resident Evil 2002.mkv",
    "C++ & Friends #1 (50% off).mp4",
    "Tom's ~Movie~ [1080p], part 2.mkv",
    "సలార్ Salaar.mkv",
    "Amélie.mp4",
    "a~20b.mkv",
    "100%.mkv",
)

/** java.net.URLEncoder, exactly as Nova calls it. */
fun javaUrlEncode(text: String): String = URLEncoder.encode(text, "UTF-8")

/** Decodes %XX but not "+", like android.net.Uri.getLastPathSegment(). */
fun uriDecode(text: String): String = io.github.sampathkosireddy.homemediaserver.dlna.Ids.percentDecode(text)

/**
 * What players send back for an ID we gave them. Nova URL-encodes the ID into a
 * Uri, reads it back with getLastPathSegment() and, in its folder listing,
 * URLDecoder.decode()s it again ("+" becomes a space).
 */
val PLAYER_MANGLING: Map<String, (String) -> String> = mapOf(
    "as given" to { id -> id },
    "nova listing" to { id -> URLDecoder.decode(uriDecode(javaUrlEncode(id)), "UTF-8") },
    "nova without URLDecoder" to { id -> uriDecode(javaUrlEncode(id)) },
    "percent-encoded" to { id -> id.split('/').joinToString("/") { javaUrlEncode(it).replace("+", "%20") } },
)

/** A folder tree like the Windows tests use: tricky names, plus a file outside it. */
fun makeTrickyTree(base: File): File {
    val root = File(base, "Videos")
    val folder = File(root, "Resident Evil")
    folder.mkdirs()
    TRICKY_NAMES.forEachIndexed { i, name -> File(folder, name).writeBytes(ByteArray(100 + i) { i.toByte() }) }
    File(root, "Screen Recordings").mkdir()
    File(root, "C++ & 100% (Telugu) తెలుగు").mkdir()
    File(root, "Episode 10.mp4").writeBytes(ByteArray(10))
    File(root, "Episode 2.mp4").writeBytes(ByteArray(10))
    File(root, ".hidden.mkv").writeBytes(ByteArray(1))
    File(root, "notes.txt").writeText("not media")
    File(base, "secret.mkv").writeText("outside the shared folder")
    return root
}

data class RawResponse(val status: Int, val headers: Map<String, String>, val body: ByteArray) {
    val text: String get() = String(body, Charsets.UTF_8)
}

/** A bare-bones HTTP client, so tests can send SUBSCRIBE, odd paths and split bodies. */
fun rawRequest(
    port: Int,
    method: String,
    path: String,
    headers: Map<String, String> = emptyMap(),
    body: ByteArray? = null,
    bodyDelayMs: Long = 0,
): RawResponse {
    Socket("127.0.0.1", port).use { s ->
        s.soTimeout = 10_000
        val head = StringBuilder("$method $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n")
        headers.forEach { (k, v) -> head.append("$k: $v\r\n") }
        if (body != null) head.append("Content-Length: ${body.size}\r\n")
        head.append("\r\n")
        val out = s.getOutputStream()
        out.write(head.toString().toByteArray(Charsets.UTF_8))
        out.flush()
        if (body != null) {
            if (bodyDelayMs > 0) Thread.sleep(bodyDelayMs)
            out.write(body)
            out.flush()
        }
        val all = ByteArrayOutputStream()
        s.getInputStream().copyTo(all)
        val bytes = all.toByteArray()
        val split = (0 until bytes.size - 3).first {
            bytes[it] == '\r'.code.toByte() && bytes[it + 1] == '\n'.code.toByte() &&
                bytes[it + 2] == '\r'.code.toByte() && bytes[it + 3] == '\n'.code.toByte()
        }
        val lines = String(bytes, 0, split, Charsets.UTF_8).split("\r\n")
        val status = lines.first().split(' ')[1].toInt()
        val hdrs = lines.drop(1).associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        return RawResponse(status, hdrs, bytes.copyOfRange(split + 4, bytes.size))
    }
}
