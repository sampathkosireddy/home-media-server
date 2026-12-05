package io.github.sampathkosireddy.homemediaserver.dlna

/** XML text content. */
fun xmlEscape(text: String): String {
    val out = StringBuilder(text.length + 16)
    for (c in text) {
        when (c) {
            '&' -> out.append("&amp;")
            '<' -> out.append("&lt;")
            '>' -> out.append("&gt;")
            else -> out.append(c)
        }
    }
    return out.toString()
}

/** An XML attribute value, including its surrounding double quotes. */
fun xmlAttr(text: String): String {
    val out = StringBuilder(text.length + 18).append('"')
    for (c in text) {
        when (c) {
            '&' -> out.append("&amp;")
            '<' -> out.append("&lt;")
            '>' -> out.append("&gt;")
            '"' -> out.append("&quot;")
            '\n' -> out.append("&#10;")
            '\r' -> out.append("&#13;")
            '\t' -> out.append("&#9;")
            else -> out.append(c)
        }
    }
    return out.append('"').toString()
}

/** Percent-encode a URL path like Python's quote(): keeps letters, digits, "_.-~" and "/". */
fun quotePath(path: String): String {
    val out = StringBuilder(path.length + 16)
    for (b in path.toByteArray(Charsets.UTF_8)) {
        val v = b.toInt() and 0xFF
        val c = v.toChar()
        if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '_' || c == '.' || c == '-' ||
            c == '~' || c == '/'
        ) {
            out.append(c)
        } else {
            out.append('%').append("0123456789ABCDEF"[v shr 4]).append("0123456789ABCDEF"[v and 0xF])
        }
    }
    return out.toString()
}
