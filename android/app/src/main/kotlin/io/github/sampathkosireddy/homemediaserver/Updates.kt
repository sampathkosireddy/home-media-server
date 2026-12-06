package io.github.sampathkosireddy.homemediaserver

/** A release as GitHub lists it. [apkUrl] is its APK download, if it has one. */
data class Release(
    val tag: String,
    val pageUrl: String,
    val apkUrl: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
)

/** An Android release: its version ("0.3.0") and where to get it. */
data class AppRelease(val version: String, val url: String)

/**
 * Finding the newest Android release. The repository's releases hold both
 * apps: the Windows app is tagged "v1.2.3" and the Android app "android-v1.2.3".
 */
object Updates {
    const val TAG_PREFIX = "android-v"
    const val RELEASES_API = "https://api.github.com/repos/sampathkosireddy/home-media-server/releases?per_page=30"
    /** Only links into this repository's releases are ever opened. */
    const val RELEASES_PAGE = "https://github.com/sampathkosireddy/home-media-server/releases/"
    const val CHECK_EVERY_MS = 24 * 60 * 60 * 1000L

    /** "0.10.2" as [0, 10, 2]; null unless it's plain numbers and dots. */
    fun parse(version: String): List<Int>? =
        version.split('.').map { part -> part.toIntOrNull()?.takeIf { it >= 0 } ?: return null }

    /** Compares versions number by number, so 0.10.0 is newer than 0.9.0, and 1.0 equals 1.0.0. */
    fun compare(a: String, b: String): Int {
        val x = parse(a) ?: return -1
        val y = parse(b) ?: return 1
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    fun isNewer(candidate: String, installed: String): Boolean =
        parse(candidate) != null && compare(candidate, installed) > 0

    /** The newest finished Android release, linking to its APK (or its page if it has none). */
    fun newest(releases: List<Release>): AppRelease? =
        releases.asSequence()
            .filter { !it.draft && !it.prerelease && it.tag.startsWith(TAG_PREFIX) }
            .mapNotNull { r ->
                val version = r.tag.removePrefix(TAG_PREFIX)
                val url = r.apkUrl?.takeIf { it.startsWith(RELEASES_PAGE) } ?: r.pageUrl.takeIf { it.startsWith(RELEASES_PAGE) }
                if (parse(version) == null || url == null) null else AppRelease(version, url)
            }
            .maxWithOrNull { a, b -> compare(a.version, b.version) }
}
