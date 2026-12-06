package io.github.sampathkosireddy.homemediaserver

import io.github.sampathkosireddy.homemediaserver.dlna.Node

/** A video in Android's media index. [relativePath] is its folder, like "Download/Movies/". */
data class MediaRow(val id: Long, val volume: String, val relativePath: String, val name: String, val size: Long)

/**
 * Turns the media index's flat list of videos in Download into folders.
 * Shared storage ignores case, so names match case-insensitively.
 */
object DownloadTree {
    const val FOLDER = "Download"

    /** Selection argument for everything in Download and the folders inside it. */
    const val PATTERN = "$FOLDER/%"

    /** The folders below Download that a video is in ("Download/A/B/" gives [A, B]), or null if it isn't in Download. */
    fun foldersOf(relativePath: String): List<String>? {
        val segments = relativePath.split('/').filter { it.isNotEmpty() }
        if (segments.firstOrNull()?.equals(FOLDER, ignoreCase = true) != true) return null
        return segments.drop(1)
    }

    /** The video or folder at [parts]; an empty [parts] is Download itself, even with no videos in it. */
    fun stat(rows: List<MediaRow>, parts: List<String>): Node? {
        if (parts.isEmpty()) return Node(FOLDER, isDir = true)
        file(rows, parts)?.let { return Node(it.name, isDir = false, it.size) }
        return if (isFolder(rows, parts)) Node(parts.last(), isDir = true) else null
    }

    /** What's directly inside the folder at [parts]: subfolders, then files, each name once. */
    fun children(rows: List<MediaRow>, parts: List<String>): List<Node> {
        val dirs = LinkedHashMap<String, Node>()
        val files = LinkedHashMap<String, Node>()
        for (row in rows) {
            val rest = below(row, parts) ?: continue
            if (rest.isEmpty()) files.putIfAbsent(row.name.lowercase(), Node(row.name, false, row.size))
            else dirs.putIfAbsent(rest[0].lowercase(), Node(rest[0], true))
        }
        return dirs.values + files.values
    }

    /** The video at [parts], if there is one. */
    fun file(rows: List<MediaRow>, parts: List<String>): MediaRow? {
        val name = parts.lastOrNull() ?: return null
        val folder = parts.dropLast(1)
        return rows.firstOrNull { below(it, folder)?.isEmpty() == true && it.name.equals(name, ignoreCase = true) }
    }

    /** Whether [parts] is a folder. Folders only show up here if a video is somewhere inside them. */
    fun isFolder(rows: List<MediaRow>, parts: List<String>): Boolean = rows.any { below(it, parts) != null }

    /** The folders between [parts] and the video, or null if the video isn't inside [parts]. */
    private fun below(row: MediaRow, parts: List<String>): List<String>? {
        val folders = foldersOf(row.relativePath) ?: return null
        if (folders.size < parts.size) return null
        for (i in parts.indices) if (!folders[i].equals(parts[i], ignoreCase = true)) return null
        return folders.drop(parts.size)
    }
}
