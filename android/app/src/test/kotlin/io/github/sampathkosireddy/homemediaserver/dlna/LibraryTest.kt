package io.github.sampathkosireddy.homemediaserver.dlna

import io.github.sampathkosireddy.homemediaserver.FileStorage
import io.github.sampathkosireddy.homemediaserver.PLAYER_MANGLING
import io.github.sampathkosireddy.homemediaserver.TRICKY_NAMES
import io.github.sampathkosireddy.homemediaserver.makeTrickyTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var lib: Library
    private lateinit var rid: String

    @Before
    fun setUp() {
        val root = makeTrickyTree(tmp.root)
        rid = rootIdFor(root.path)
        lib = Library(listOf(Root(rid, root.path, "Videos")), FileStorage())
    }

    @Test
    fun topLevelListsSharedFolders() {
        val top = lib.children(Ids.ROOT)
        assertEquals(listOf("Videos"), top.map { it.title })
        assertEquals(rid, top.single().objectId)
    }

    @Test
    fun folderListingSkipsHiddenAndNonMediaAndSortsNaturally() {
        val titles = lib.children(rid).map { it.title }
        assertEquals(
            listOf("C++ & 100% (Telugu) తెలుగు", "Resident Evil", "Screen Recordings", "Episode 2", "Episode 10"),
            titles,
        )
    }

    @Test
    fun idsArePlain() {
        val evil = lib.children(rid).first { it.title == "Resident Evil" }
        for (e in listOf(evil) + lib.children(evil.objectId)) {
            assertTrue(e.objectId, e.objectId.matches(Regex("[A-Za-z0-9._~/-]+")))
        }
    }

    @Test
    fun idsSurviveWhatPlayersDoToThem() {
        val evil = lib.children(rid).first { it.title == "Resident Evil" }
        for ((how, mangle) in PLAYER_MANGLING) {
            val children = lib.children(mangle(evil.objectId))
            assertEquals(how, TRICKY_NAMES.size, children.size)
            for (child in children) {
                val found = lib.entry(mangle(child.objectId))
                assertEquals(how, child.parts, found.parts)
                assertEquals(how, child.objectId, found.objectId)
            }
        }
    }

    @Test
    fun mediaPathsAndRawNamesStillWork() {
        assertEquals("Amélie", lib.resolveFile("$rid/Resident Evil/Amélie.mp4").title)
        assertEquals("100%", lib.resolveFile("$rid/Resident Evil/100%.mkv").title)
        assertEquals("C++ & Friends #1 (50% off)", lib.resolveFile("$rid/Resident Evil/C++ & Friends #1 (50% off).mp4").title)
    }

    @Test
    fun metadataHasParentsAndRealSizes() {
        val file = lib.resolveFile("$rid/Resident~20Evil/Am~C3~A9lie.mp4")
        assertEquals("$rid/Resident~20Evil", file.parentId)
        assertEquals(104L, file.size)
        assertEquals("Amélie.mp4", file.fileName)
        assertEquals(Ids.ROOT, lib.entry(rid).parentId)
    }

    @Test
    fun anythingOutsideTheSharedFolderIsRefused() {
        for (bad in listOf("$rid/../secret.mkv", "$rid/~2E~2E/secret.mkv", "$rid/..%2Fsecret.mkv",
            "$rid/Resident Evil/../../secret.mkv", "nope/secret.mkv", "$rid/notes.txt")) {
            assertThrows(bad, NotFound::class.java) { lib.resolveFile(bad) }
        }
        assertThrows(NotFound::class.java) { lib.resolveFile(rid) }  // a folder isn't a file
    }
}
