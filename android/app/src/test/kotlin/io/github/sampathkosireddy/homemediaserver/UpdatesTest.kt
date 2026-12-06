package io.github.sampathkosireddy.homemediaserver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    private val page = Updates.RELEASES_PAGE

    private fun android(version: String, apk: Boolean = true, draft: Boolean = false, prerelease: Boolean = false) = Release(
        tag = "android-v$version",
        pageUrl = "${page}tag/android-v$version",
        apkUrl = if (apk) "${page}download/android-v$version/HomeMediaServer-$version.apk" else null,
        draft = draft,
        prerelease = prerelease,
    )

    private fun windows(version: String) = Release("v$version", "${page}tag/v$version")

    @Test
    fun comparesNumberByNumber() {
        assertTrue(Updates.isNewer("0.10.0", "0.9.0"))
        assertTrue(Updates.isNewer("1.0.0", "0.99.99"))
        assertTrue(Updates.isNewer("0.2.1", "0.2"))
        assertFalse(Updates.isNewer("0.2.0", "0.2"))
        assertFalse(Updates.isNewer("0.1.0", "0.2.0"))
        assertFalse(Updates.isNewer("0.2.0", "0.2.0"))
        assertFalse(Updates.isNewer("0.3.0-beta", "0.2.0"))
        assertFalse(Updates.isNewer("", "0.2.0"))
    }

    @Test
    fun picksTheNewestAndroidReleaseAndIgnoresWindows() {
        val releases = listOf(windows("9.0.0"), android("0.2.0"), android("0.10.0"), android("0.9.1"), windows("0.2.0"))
        assertEquals(AppRelease("0.10.0", "${page}download/android-v0.10.0/HomeMediaServer-0.10.0.apk"), Updates.newest(releases))
    }

    @Test
    fun skipsDraftsPrereleasesAndOddTags() {
        val releases = listOf(
            android("0.2.0"),
            android("0.3.0", draft = true),
            android("0.4.0", prerelease = true),
            Release("android-vnext", "${page}tag/android-vnext"),
        )
        assertEquals("0.2.0", Updates.newest(releases)?.version)
        assertNull(Updates.newest(listOf(windows("0.2.0"))))
        assertNull(Updates.newest(emptyList()))
    }

    @Test
    fun linksToThePageWithoutAnApkAndNeverOutsideTheRepository() {
        assertEquals("${page}tag/android-v0.3.0", Updates.newest(listOf(android("0.3.0", apk = false)))?.url)
        val elsewhere = Release("android-v0.5.0", "https://example.com/tag/android-v0.5.0", "https://example.com/evil.apk")
        assertNull(Updates.newest(listOf(elsewhere)))
        val apkElsewhere = android("0.5.0").copy(apkUrl = "https://example.com/evil.apk")
        assertEquals("${page}tag/android-v0.5.0", Updates.newest(listOf(apkElsewhere))?.url)
    }
}
