package io.github.sampathkosireddy.homemediaserver

import android.content.Context
import org.json.JSONArray
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * Asks GitHub for the repository's releases and remembers the newest Android
 * one. Nothing is sent but the request itself and the app's version.
 */
class UpdateChecker(context: Context) {
    private val settings = AppSettings(context)

    /** The newest Android release (which may be the one installed). Throws if GitHub can't be reached. */
    fun check(): AppRelease? {
        val connection = URL(Updates.RELEASES_API).openConnection() as HttpsURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "HomeMediaServer-Android/${BuildConfig.VERSION_NAME}")
        try {
            if (connection.responseCode != 200) throw IOException("GitHub answered ${connection.responseCode}")
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val newest = Updates.newest(parse(body))
            settings.saveUpdateCheck(newest)
            return newest
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(json: String): List<Release> {
        val array = JSONArray(json)
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val assets = o.optJSONArray("assets")
            val apk = (0 until (assets?.length() ?: 0))
                .map { assets!!.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
            Release(
                tag = o.optString("tag_name"),
                pageUrl = o.optString("html_url"),
                apkUrl = apk?.optString("browser_download_url"),
                draft = o.optBoolean("draft"),
                prerelease = o.optBoolean("prerelease"),
            )
        }
    }
}
