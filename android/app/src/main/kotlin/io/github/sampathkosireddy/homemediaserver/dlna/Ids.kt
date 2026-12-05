package io.github.sampathkosireddy.homemediaserver.dlna

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Object IDs, the same scheme as the Windows app (library.py):
 *
 *   "0"                    the top level, listing every shared folder
 *   "<root>"               a shared folder (8 hex chars derived from it)
 *   "<root>/<a>/<b.mkv>"   something inside it: one encoded name per level
 *
 * Each name keeps only letters, digits, "-", "." and "_"; anything else becomes
 * "~XX" per UTF-8 byte, so "Resident Evil" is "Resident~20Evil". Players mangle
 * IDs with spaces, "+" or "%": Nova URL-encodes an ID and then decodes it twice,
 * turning "+" into a space and breaking "%". Plain IDs survive that.
 */
object Ids {
    const val ROOT = "0"
    const val ROOT_PARENT = "-1"
    private const val ESCAPE = '~'
    private const val HEX = "0123456789ABCDEF"
    private val BAD_PART_CHARS = charArrayOf('/', '\\', ':', '\u0000')

    private fun isSafe(c: Char): Boolean =
        c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '.' || c == '_'

    /** One file or folder name as it appears in an object ID. */
    fun encodeName(name: String): String {
        val out = StringBuilder(name.length)
        var i = 0
        while (i < name.length) {
            val cp = name.codePointAt(i)
            val len = Character.charCount(cp)
            if (cp < 128 && isSafe(cp.toChar())) {
                out.append(cp.toChar())
            } else {
                for (b in name.substring(i, i + len).toByteArray(Charsets.UTF_8)) {
                    val v = b.toInt() and 0xFF
                    out.append(ESCAPE).append(HEX[v shr 4]).append(HEX[v and 0xF])
                }
            }
            i += len
        }
        return out.toString()
    }

    /** Undo [encodeName], or null if [text] isn't in that form. */
    fun decodeName(text: String): String? {
        val buf = ByteArrayOutputStream(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == ESCAPE -> {
                    if (i + 3 > text.length) return null
                    val hi = Character.digit(text[i + 1], 16)
                    val lo = Character.digit(text[i + 2], 16)
                    if (hi < 0 || lo < 0) return null
                    buf.write(hi * 16 + lo)
                    i += 3
                }
                isSafe(c) -> { buf.write(c.code); i += 1 }
                else -> return null
            }
        }
        return strictUtf8(buf.toByteArray())
    }

    fun makeId(rootId: String, parts: List<String>): String =
        (listOf(rootId) + parts.map(::encodeName)).joinToString("/")

    /** The ID as sent, then the forms a player may have turned ours into. */
    fun variants(objectId: String): List<String> {
        val out = linkedSetOf(objectId)
        if ('+' in objectId) out += objectId.replace('+', ' ')
        if ('%' in objectId) out += percentDecode(objectId)
        return out.toList()
    }

    fun safeParts(parts: List<String>): Boolean =
        parts.all { p -> p.isNotEmpty() && p != "." && p != ".." && p.none { it in BAD_PART_CHARS } }

    /**
     * Decode %XX escapes as UTF-8, leaving "+" alone (paths, not form data).
     * Malformed escapes are kept as written, like Python's urllib.parse.unquote.
     */
    fun percentDecode(text: String): String {
        if ('%' !in text) return text
        val out = StringBuilder(text.length)
        val bytes = ByteArrayOutputStream()  // a run of %XX escapes, decoded together
        fun flush() {
            if (bytes.size() > 0) {
                out.append(String(bytes.toByteArray(), Charsets.UTF_8))
                bytes.reset()
            }
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '%' && i + 2 < text.length) {
                val hi = Character.digit(text[i + 1], 16)
                val lo = Character.digit(text[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    bytes.write(hi * 16 + lo)
                    i += 3
                    continue
                }
            }
            flush()
            out.append(c)
            i++
        }
        flush()
        return out.toString()
    }

    private fun strictUtf8(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: CharacterCodingException) {
        null
    }
}
