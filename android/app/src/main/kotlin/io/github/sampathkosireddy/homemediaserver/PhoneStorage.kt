package io.github.sampathkosireddy.homemediaserver

import android.content.Context
import io.github.sampathkosireddy.homemediaserver.dlna.Node
import io.github.sampathkosireddy.homemediaserver.dlna.OpenedFile
import io.github.sampathkosireddy.homemediaserver.dlna.Root
import io.github.sampathkosireddy.homemediaserver.dlna.Storage
import io.github.sampathkosireddy.homemediaserver.dlna.rootIdFor

/**
 * Everything the TV can see: folders picked with the folder picker, plus the
 * Download folder's videos. Each shared folder's key says which one holds it.
 */
class PhoneStorage(context: Context) : Storage {
    private val picked = SafStorage(context)
    private val downloads = DownloadsStorage(context)

    /** The shared folders as library roots, with clashing names told apart. */
    fun roots(keys: List<String>): List<Root> {
        val seen = mutableMapOf<String, Int>()
        return keys.map { key ->
            val base = displayName(key) ?: "Folder"
            val n = (seen[base.lowercase()] ?: 0) + 1
            seen[base.lowercase()] = n
            Root(rootIdFor(key), key, if (n == 1) base else "$base ($n)")
        }
    }

    /** The folder's own name, or null if it's gone or access was revoked. */
    fun displayName(key: String): String? =
        if (key == DownloadsStorage.KEY) DownloadsStorage.NAME else picked.displayName(key)

    /** Where the folder lives, e.g. "Phone storage › DCIM". */
    fun location(key: String): String? =
        if (key == DownloadsStorage.KEY) "Phone storage · videos only" else picked.location(key)

    private fun of(root: Root): Storage = if (root.key == DownloadsStorage.KEY) downloads else picked

    override fun stat(root: Root, parts: List<String>): Node? = of(root).stat(root, parts)
    override fun list(root: Root, parts: List<String>): List<Node>? = of(root).list(root, parts)
    override fun open(root: Root, parts: List<String>): OpenedFile = of(root).open(root, parts)
}
