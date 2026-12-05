package io.github.sampathkosireddy.homemediaserver.dlna

import java.io.Closeable
import java.nio.channels.FileChannel
import java.security.MessageDigest

/** A shared folder. [key] identifies it to the [Storage] (a tree URI on Android). */
data class Root(val id: String, val key: String, val name: String)

/** A file or folder as the storage reports it. */
data class Node(val name: String, val isDir: Boolean, val size: Long = 0)

/** An open media file, read through a seekable channel. */
class OpenedFile(val size: Long, val channel: FileChannel, private val onClose: Closeable) : Closeable {
    override fun close() {
        runCatching { channel.close() }
        runCatching { onClose.close() }
    }
}

/**
 * Where the files actually are. [parts] are real names below the root; an empty
 * list means the shared folder itself. Implementations return null (or throw
 * [NotFound] from [open]) for anything missing.
 */
interface Storage {
    fun stat(root: Root, parts: List<String>): Node?
    fun list(root: Root, parts: List<String>): List<Node>?
    fun open(root: Root, parts: List<String>): OpenedFile
}

class NotFound(message: String) : Exception(message)

data class Entry(
    val objectId: String,
    val parentId: String,
    val title: String,
    val isDir: Boolean,
    val size: Long = 0,
    val kind: MediaTypes.Kind? = null,
    val mime: String? = null,
    /** "<root>/<real>/<names>", for /media URLs. */
    val mediaPath: String = "",
    val root: Root? = null,
    val parts: List<String> = emptyList(),
) {
    /** The real file name (with extension) for files, the title for folders. */
    val fileName: String get() = parts.lastOrNull() ?: title
}

fun rootIdFor(key: String): String {
    val digest = MessageDigest.getInstance("SHA-1").digest(key.toByteArray(Charsets.UTF_8))
    return digest.take(4).joinToString("") { "%02x".format(it) }
}

/** Hidden files are never listed. */
fun isHidden(name: String): Boolean = name.startsWith(".") || name.startsWith("$")

/** Sorts "Episode 2" before "Episode 10". */
object NaturalOrder : Comparator<String> {
    private val DIGITS = Regex("""(\d+)""")

    private fun key(name: String): List<String> = DIGITS.split(name.lowercase()).let { texts ->
        // Interleave text and number runs: text, number, text, number, ...
        val numbers = DIGITS.findAll(name.lowercase()).map { it.value }.toList()
        buildList {
            texts.forEachIndexed { i, t ->
                add(t)
                if (i < numbers.size) add(numbers[i])
            }
        }
    }

    override fun compare(a: String, b: String): Int {
        val ka = key(a)
        val kb = key(b)
        for (i in 0 until minOf(ka.size, kb.size)) {
            val c = if (i % 2 == 1) compareNumbers(ka[i], kb[i]) else ka[i].compareTo(kb[i])
            if (c != 0) return c
        }
        return ka.size.compareTo(kb.size)
    }

    private fun compareNumbers(a: String, b: String): Int {
        val x = a.trimStart('0')
        val y = b.trimStart('0')
        return if (x.length != y.length) x.length.compareTo(y.length) else x.compareTo(y)
    }
}

class Library(roots: List<Root>, private val storage: Storage, val title: String = "Media") {
    private val roots: Map<String, Root> = roots.associateBy { it.id }

    val rootList: List<Root> get() = roots.values.toList()

    /** Metadata for one object (folder or media file). */
    fun entry(objectId: String): Entry {
        if (objectId == Ids.ROOT) {
            return Entry(Ids.ROOT, Ids.ROOT_PARENT, title, isDir = true)
        }
        val (root, parts, node) = locate(objectId)
        val canonical = Ids.makeId(root.id, parts)
        val parentId = if (parts.isEmpty()) Ids.ROOT else Ids.makeId(root.id, parts.dropLast(1))
        val mediaPath = (listOf(root.id) + parts).joinToString("/")
        if (node.isDir) {
            val title = parts.lastOrNull() ?: root.name
            return Entry(canonical, parentId, title, true, mediaPath = mediaPath, root = root, parts = parts)
        }
        val type = if (parts.isEmpty()) null else MediaTypes.of(parts.last())
        if (type != null) {
            return Entry(canonical, parentId, MediaTypes.stem(parts.last()), false, node.size,
                type.first, type.second, mediaPath, root, parts)
        }
        throw NotFound(objectId)
    }

    /** A media file, by object ID or by its /media path. */
    fun resolveFile(objectId: String): Entry {
        val entry = entry(objectId)
        if (entry.isDir) throw NotFound(objectId)
        return entry
    }

    fun children(objectId: String): List<Entry> {
        if (objectId == Ids.ROOT) {
            return roots.values
                .filter { storage.stat(it, emptyList())?.isDir == true }
                .sortedWith(compareBy(NaturalOrder) { it.name })
                .map { Entry(it.id, Ids.ROOT, it.name, true, mediaPath = it.id, root = it) }
        }
        val (root, parts, node) = locate(objectId)
        if (!node.isDir) throw NotFound(objectId)
        val listing = storage.list(root, parts) ?: throw NotFound(objectId)
        val parentId = Ids.makeId(root.id, parts)
        val parentMedia = (listOf(root.id) + parts).joinToString("/")
        val dirs = mutableListOf<Entry>()
        val files = mutableListOf<Entry>()
        for (child in listing) {
            if (isHidden(child.name) || !Ids.safeParts(listOf(child.name))) continue
            val childId = "$parentId/${Ids.encodeName(child.name)}"
            val childParts = parts + child.name
            val mediaPath = "$parentMedia/${child.name}"
            if (child.isDir) {
                dirs += Entry(childId, parentId, child.name, true, mediaPath = mediaPath, root = root, parts = childParts)
            } else {
                val type = MediaTypes.of(child.name) ?: continue
                files += Entry(childId, parentId, MediaTypes.stem(child.name), false, child.size,
                    type.first, type.second, mediaPath, root, childParts)
            }
        }
        dirs.sortWith(compareBy(NaturalOrder) { it.title })
        files.sortWith(compareBy(NaturalOrder) { it.fileName })
        return dirs + files
    }

    fun open(entry: Entry): OpenedFile {
        val root = entry.root ?: throw NotFound(entry.objectId)
        return storage.open(root, entry.parts)
    }

    /**
     * (root, real names, node) for an object ID or a /media path. Tries our
     * encoded form first, then the names as written, then the forms players
     * turn IDs into. The first one that exists wins; every candidate gets the
     * same safety checks.
     */
    private fun locate(objectId: String): Triple<Root, List<String>, Node> {
        val tried = mutableSetOf<List<String>>()
        for (variant in Ids.variants(objectId)) {
            val rid = variant.substringBefore('/')
            val rest = if ('/' in variant) variant.substringAfter('/') else ""
            val root = roots[rid] ?: continue
            val raw = if (rest.isEmpty()) emptyList() else rest.split('/')
            val decoded = raw.map { Ids.decodeName(it) }
            val candidates = mutableListOf(raw)
            if (decoded.all { it != null }) candidates.add(0, decoded.map { it!! })
            for (parts in candidates) {
                val key = listOf(rid) + parts
                if (key in tried || !Ids.safeParts(parts)) continue
                tried += key
                val node = storage.stat(root, parts) ?: continue
                return Triple(root, parts, node)
            }
        }
        throw NotFound(objectId)
    }
}
