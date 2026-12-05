package io.github.sampathkosireddy.homemediaserver.dlna

/** What we serve, by file extension (same list as the Windows app). */
object MediaTypes {
    enum class Kind { VIDEO, AUDIO, IMAGE }

    private val VIDEO = mapOf(
        "mkv" to "video/x-matroska", "mp4" to "video/mp4", "m4v" to "video/mp4",
        "mov" to "video/quicktime", "avi" to "video/x-msvideo", "divx" to "video/x-msvideo",
        "wmv" to "video/x-ms-wmv", "asf" to "video/x-ms-asf", "webm" to "video/webm",
        "flv" to "video/x-flv", "ts" to "video/mp2t", "m2ts" to "video/mp2t", "mts" to "video/mp2t",
        "mpg" to "video/mpeg", "mpeg" to "video/mpeg", "vob" to "video/mpeg",
        "3gp" to "video/3gpp", "ogv" to "video/ogg",
    )
    private val AUDIO = mapOf(
        "mp3" to "audio/mpeg", "flac" to "audio/flac", "m4a" to "audio/mp4", "aac" to "audio/aac",
        "ogg" to "audio/ogg", "opus" to "audio/ogg", "wav" to "audio/wav", "wma" to "audio/x-ms-wma",
    )
    private val IMAGE = mapOf(
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "gif" to "image/gif",
        "webp" to "image/webp", "bmp" to "image/bmp", "heic" to "image/heic",
    )

    private val ALL: Map<String, Pair<Kind, String>> =
        VIDEO.mapValues { Kind.VIDEO to it.value } +
            AUDIO.mapValues { Kind.AUDIO to it.value } +
            IMAGE.mapValues { Kind.IMAGE to it.value }

    /** (kind, MIME type) for a media file name, or null if we don't serve it. */
    fun of(name: String): Pair<Kind, String>? = ALL[extension(name)]

    fun allMimeTypes(): List<String> = ALL.values.map { it.second }.distinct().sorted()

    /** Like Python's os.path.splitext: ".hidden" has no extension. */
    fun extension(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return ""
        return name.substring(dot + 1).lowercase()
    }

    fun stem(name: String): String {
        val ext = extension(name)
        return if (ext.isEmpty()) name else name.substring(0, name.length - ext.length - 1)
    }
}

/** DLNA.ORG_OP=01: byte seeking supported. FLAGS: streaming transfer mode, DLNA 1.5. */
const val DLNA_FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

fun protocolInfo(mime: String): String = "http-get:*:$mime:$DLNA_FEATURES"

class RangeNotSatisfiable : Exception()

private val RANGE = Regex("""^\s*bytes\s*=\s*(\d*)\s*-\s*(\d*)\s*$""", RegexOption.IGNORE_CASE)

/**
 * The inclusive byte range a request asks for, null to send the whole file, or
 * throws [RangeNotSatisfiable]. Handles "bytes=N-M", the open-ended "bytes=N-"
 * players send when seeking, and the suffix form "bytes=-N". Multi-range
 * requests are answered with the whole file, which HTTP allows.
 */
fun parseRange(header: String?, size: Long): LongRange? {
    if (header.isNullOrBlank() || ',' in header) return null
    val match = RANGE.matchEntire(header) ?: return null
    val (first, last) = match.destructured
    if (first.isEmpty() && last.isEmpty()) return null
    if (first.isEmpty()) {
        val suffix = last.toBigInteger()
        if (suffix.signum() == 0 || size == 0L) throw RangeNotSatisfiable()
        val start = if (suffix >= size.toBigInteger()) 0L else size - suffix.toLong()
        return start..(size - 1)
    }
    val start = first.toBigInteger()
    if (last.isNotEmpty() && last.toBigInteger() < start) return null  // malformed: ignore it
    if (start >= size.toBigInteger()) throw RangeNotSatisfiable()
    val end = if (last.isEmpty()) size - 1 else minOf(last.toBigInteger(), (size - 1).toBigInteger()).toLong()
    return start.toLong()..end
}
