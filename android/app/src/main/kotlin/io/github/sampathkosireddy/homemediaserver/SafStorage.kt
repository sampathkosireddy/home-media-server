package io.github.sampathkosireddy.homemediaserver

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import io.github.sampathkosireddy.homemediaserver.dlna.Node
import io.github.sampathkosireddy.homemediaserver.dlna.NotFound
import io.github.sampathkosireddy.homemediaserver.dlna.OpenedFile
import io.github.sampathkosireddy.homemediaserver.dlna.Root
import io.github.sampathkosireddy.homemediaserver.dlna.Storage
import io.github.sampathkosireddy.homemediaserver.dlna.rootIdFor
import java.io.FileInputStream

/**
 * Folders the user picked with Android's folder picker (Storage Access
 * Framework). A [Root.key] is the picker's tree URI; no storage permission is
 * needed, only the access the user granted to each folder.
 */
class SafStorage(context: Context) : Storage {
    private val resolver = context.applicationContext.contentResolver

    companion object {
        /** Phone storage and SD cards, whose document IDs are "volume:path/to/file". */
        const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
        private val STAT = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        private val LIST = arrayOf(Document.COLUMN_DOCUMENT_ID) + STAT
    }

    /** The shared folders as library roots, with clashing names told apart. */
    fun roots(treeUris: List<String>): List<Root> {
        val seen = mutableMapOf<String, Int>()
        return treeUris.map { key ->
            val base = displayName(key) ?: "Folder"
            val n = (seen[base.lowercase()] ?: 0) + 1
            seen[base.lowercase()] = n
            Root(rootIdFor(key), key, if (n == 1) base else "$base ($n)")
        }
    }

    /** The picked folder's own name, or null if it's gone or access was revoked. */
    fun displayName(treeUri: String): String? = runCatching {
        val tree = Uri.parse(treeUri)
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        query(doc, arrayOf(Document.COLUMN_DISPLAY_NAME))?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    /** Where the picked folder lives, e.g. "Phone storage › DCIM". */
    fun location(treeUri: String): String? = runCatching {
        val tree = Uri.parse(treeUri)
        if (tree.authority == EXTERNAL_STORAGE) FolderLabels.location(DocumentsContract.getTreeDocumentId(tree))
        else "Storage"
    }.getOrNull()

    override fun stat(root: Root, parts: List<String>): Node? = runCatching {
        val tree = Uri.parse(root.key)
        val id = documentId(tree, parts) ?: return null
        query(DocumentsContract.buildDocumentUriUsingTree(tree, id), STAT)?.use { c ->
            if (!c.moveToFirst()) return null
            node(c, 0)
        }
    }.getOrNull()

    override fun list(root: Root, parts: List<String>): List<Node>? = runCatching {
        val tree = Uri.parse(root.key)
        val id = documentId(tree, parts) ?: return null
        query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), LIST)?.use { c ->
            buildList { while (c.moveToNext()) add(node(c, 1)) }
        }
    }.getOrNull()

    override fun open(root: Root, parts: List<String>): OpenedFile {
        val tree = Uri.parse(root.key)
        val id = documentId(tree, parts) ?: throw NotFound(parts.joinToString("/"))
        val pfd = resolver.openFileDescriptor(DocumentsContract.buildDocumentUriUsingTree(tree, id), "r")
            ?: throw NotFound(parts.joinToString("/"))
        val channel = FileInputStream(pfd.fileDescriptor).channel
        val size = pfd.statSize.takeIf { it >= 0 } ?: runCatching { channel.size() }.getOrDefault(-1L)
        return OpenedFile(size, channel, pfd)
    }

    /**
     * The document ID for names below the picked folder. Phone storage and SD
     * cards use path-like IDs, so we can build them directly; other providers
     * are walked one folder at a time.
     */
    private fun documentId(tree: Uri, parts: List<String>): String? {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        if (parts.isEmpty()) return rootId
        if (tree.authority == EXTERNAL_STORAGE) {
            val rest = parts.joinToString("/")
            return if (rootId.endsWith(":")) rootId + rest else "$rootId/$rest"
        }
        var current = rootId
        for (name in parts) {
            current = query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, current), LIST)?.use { c ->
                var found: String? = null
                while (c.moveToNext()) if (c.getString(1) == name) { found = c.getString(0); break }
                found
            } ?: return null
        }
        return current
    }

    private fun node(c: Cursor, offset: Int): Node {
        val name = c.getString(offset).orEmpty()
        val isDir = c.getString(offset + 1) == Document.MIME_TYPE_DIR
        val size = if (c.isNull(offset + 2)) 0L else c.getLong(offset + 2)
        return Node(name, isDir, size)
    }

    private fun query(uri: Uri, projection: Array<String>): Cursor? = resolver.query(uri, projection, null, null, null)
}
