package io.github.sampathkosireddy.homemediaserver.dlna

import io.github.sampathkosireddy.homemediaserver.TRICKY_NAMES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class IdsAndRangeTest {
    @Test
    fun namesRoundTripAndStayPlain() {
        for (name in TRICKY_NAMES + listOf("Resident Evil", "~", "", "plain-name_1.0", "emoji 🎬.mkv")) {
            val encoded = Ids.encodeName(name)
            assertTrue("$name -> $encoded", encoded.matches(Regex("[A-Za-z0-9._~-]*")))
            assertEquals(name, Ids.decodeName(encoded))
        }
        assertEquals("Resident~20Evil", Ids.encodeName("Resident Evil"))
    }

    @Test
    fun decodeRefusesAnythingNotInOurForm() {
        for (bad in listOf("a b", "~2", "~ZZ", "~FF", "a+b", "100%")) {
            assertNull(bad, Ids.decodeName(bad))
        }
    }

    @Test
    fun percentDecodeKeepsPlusAndBadEscapes() {
        assertEquals("a b", Ids.percentDecode("a%20b"))
        assertEquals("a+b", Ids.percentDecode("a+b"))
        assertEquals("100%", Ids.percentDecode("100%"))
        assertEquals("100%zz", Ids.percentDecode("100%zz"))
        assertEquals("సలార్", Ids.percentDecode("%E0%B0%B8%E0%B0%B2%E0%B0%BE%E0%B0%B0%E0%B1%8D"))
    }

    @Test
    fun variantsCoverWhatPlayersSend() {
        assertEquals(listOf("a+b", "a b"), Ids.variants("a+b"))
        assertEquals(listOf("a%20b", "a b"), Ids.variants("a%20b"))
        assertEquals(listOf("plain"), Ids.variants("plain"))
    }

    @Test
    fun unsafePartsAreRefused() {
        for (bad in listOf(listOf(""), listOf("."), listOf(".."), listOf("a/b"), listOf("a\\b"), listOf("C:"))) {
            assertTrue(!Ids.safeParts(bad))
        }
        assertTrue(Ids.safeParts(listOf("Resident Evil", "a b.mkv")))
    }

    @Test
    fun parseRangeMatchesTheWindowsApp() {
        val cases = listOf(
            null to null,
            "bytes=0-" to 0L..99L,
            "bytes=10-19" to 10L..19L,
            "bytes=90-200" to 90L..99L,
            "bytes=-10" to 90L..99L,
            "bytes=-500" to 0L..99L,
            "BYTES = 5 - 6" to 5L..6L,
            "bytes=5-1" to null,
            "bytes=0-1,5-6" to null,
            "items=0-1" to null,
            "bytes=-" to null,
        )
        for ((header, expected) in cases) assertEquals(header, expected, parseRange(header, 100))
        assertEquals(0L..4_999_999_999L, parseRange("bytes=0-", 5_000_000_000L))  // files over 4 GB
    }

    @Test
    fun unsatisfiableRanges() {
        for ((header, size) in listOf("bytes=100-" to 100L, "bytes=-0" to 100L, "bytes=0-" to 0L)) {
            assertThrows(RangeNotSatisfiable::class.java) { parseRange(header, size) }
        }
    }

    @Test
    fun naturalOrder() {
        val sorted = listOf("Episode 10", "episode 2", "Episode 1", "A", "10 Things", "2 Things")
            .sortedWith(NaturalOrder)
        assertEquals(listOf("2 Things", "10 Things", "A", "Episode 1", "episode 2", "Episode 10"), sorted)
    }

    @Test
    fun mediaTypes() {
        assertEquals(MediaTypes.Kind.VIDEO to "video/x-matroska", MediaTypes.of("Movie.MKV"))
        assertNull(MediaTypes.of(".mkv"))
        assertNull(MediaTypes.of("notes.txt"))
        assertEquals("C++ & Friends #1 (50% off)", MediaTypes.stem("C++ & Friends #1 (50% off).mp4"))
    }
}
