package io.github.sampathkosireddy.homemediaserver

import io.github.sampathkosireddy.homemediaserver.dlna.Ids
import io.github.sampathkosireddy.homemediaserver.dlna.Library
import io.github.sampathkosireddy.homemediaserver.dlna.Node
import io.github.sampathkosireddy.homemediaserver.dlna.NotFound
import io.github.sampathkosireddy.homemediaserver.dlna.OpenedFile
import io.github.sampathkosireddy.homemediaserver.dlna.Root
import io.github.sampathkosireddy.homemediaserver.dlna.Storage
import io.github.sampathkosireddy.homemediaserver.dlna.rootIdFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadTreeTest {
    private var nextId = 1L
    private fun row(path: String, name: String, size: Long = 100, volume: String = "external_primary") =
        MediaRow(nextId++, volume, path, name, size)

    private val rows = listOf(
        row("Download/", "Salaar.mkv", 700),
        row("Download/Movies/", "Kalki.mp4"),
        row("Download/Movies/Telugu/", "RRR.mkv"),
        row("download/movies/", "Devara.mkv"),  // the same folder, spelled differently
        row("Download/", "Salaar.mkv", 700, volume = "1234-5678"),  // the same name on an SD card
        row("Movies/", "NotInDownload.mp4"),
    )

    @Test
    fun foldersBelowDownload() {
        assertEquals(emptyList<String>(), DownloadTree.foldersOf("Download/"))
        assertEquals(listOf("Movies", "Telugu"), DownloadTree.foldersOf("Download/Movies/Telugu/"))
        assertEquals(listOf("x"), DownloadTree.foldersOf("download/x/"))
        assertNull(DownloadTree.foldersOf("Movies/"))
        assertNull(DownloadTree.foldersOf("Downloads/"))
        assertNull(DownloadTree.foldersOf(""))
    }

    @Test
    fun topLevelHasSubfoldersThenFilesEachOnce() {
        assertEquals(
            listOf(Node("Movies", true), Node("Salaar.mkv", false, 700)),
            DownloadTree.children(rows, emptyList()),
        )
    }

    @Test
    fun subfolderMatchesWhateverTheCase() {
        assertEquals(
            listOf("Telugu", "Kalki.mp4", "Devara.mkv"),
            DownloadTree.children(rows, listOf("Movies")).map { it.name },
        )
        assertEquals(listOf("RRR.mkv"), DownloadTree.children(rows, listOf("MOVIES", "telugu")).map { it.name })
        assertEquals(emptyList<Node>(), DownloadTree.children(rows, listOf("Nope")))
    }

    @Test
    fun findsFilesOnlyInTheirOwnFolder() {
        assertEquals("Kalki.mp4", DownloadTree.file(rows, listOf("Movies", "Kalki.mp4"))?.name)
        assertEquals("Kalki.mp4", DownloadTree.file(rows, listOf("movies", "KALKI.MP4"))?.name)
        assertNull(DownloadTree.file(rows, listOf("Kalki.mp4")))
        assertNull(DownloadTree.file(rows, listOf("Movies", "Telugu", "Kalki.mp4")))
        assertNull(DownloadTree.file(rows, emptyList()))
        assertNull(DownloadTree.file(rows, listOf("NotInDownload.mp4")))
    }

    @Test
    fun statTellsFoldersFromFiles() {
        assertEquals(Node("Download", true), DownloadTree.stat(emptyList(), emptyList()))
        assertEquals(Node("Movies", true), DownloadTree.stat(rows, listOf("Movies")))
        assertEquals(Node("Telugu", true), DownloadTree.stat(rows, listOf("Movies", "Telugu")))
        assertEquals(Node("RRR.mkv", false, 100), DownloadTree.stat(rows, listOf("Movies", "Telugu", "RRR.mkv")))
        assertNull(DownloadTree.stat(rows, listOf("Nope")))
        assertNull(DownloadTree.stat(rows, listOf("Salaar.mkv", "inside")))
        assertTrue(DownloadTree.isFolder(rows, listOf("movies")))
        assertFalse(DownloadTree.isFolder(rows, listOf("Movies", "Kalki.mp4")))
    }

    /** The media index standing in for MediaStore, behind the same Storage the server uses. */
    private class IndexStorage(private val rows: List<MediaRow>) : Storage {
        override fun stat(root: Root, parts: List<String>) = DownloadTree.stat(rows, parts)
        override fun list(root: Root, parts: List<String>) = DownloadTree.children(rows, parts)
        override fun open(root: Root, parts: List<String>): OpenedFile = throw NotFound(parts.joinToString("/"))
    }

    @Test
    fun libraryBrowsesDownloadAndFindsTrickyNamesHoweverPlayersMangleThem() {
        val tricky = TRICKY_NAMES.map { row("Download/Films & 50%/", it) }
        val rid = rootIdFor(DownloadsStorage.KEY)
        val lib = Library(listOf(Root(rid, DownloadsStorage.KEY, DownloadsStorage.NAME)), IndexStorage(rows + tricky))

        val top = lib.children(Ids.ROOT)
        assertEquals(listOf("Download"), top.map { it.title })
        val inside = lib.children(rid)
        assertEquals(listOf("Films & 50%", "Movies", "Salaar"), inside.map { it.title })

        val folder = inside.first()
        val files = lib.children(folder.objectId)
        assertEquals(TRICKY_NAMES.toSet(), files.map { it.fileName }.toSet())
        for (file in files) {
            for ((how, mangle) in PLAYER_MANGLING) {
                assertEquals("$how: ${file.fileName}", file.fileName, lib.resolveFile(mangle(file.objectId)).fileName)
            }
            assertEquals(file.fileName, lib.resolveFile(file.mediaPath).fileName)
        }
    }
}
