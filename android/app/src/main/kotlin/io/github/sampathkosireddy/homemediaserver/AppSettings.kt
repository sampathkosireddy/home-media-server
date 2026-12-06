package io.github.sampathkosireddy.homemediaserver

import android.content.Context
import android.os.Build
import android.provider.Settings
import io.github.sampathkosireddy.homemediaserver.server.IdleTimer
import java.util.UUID

/**
 * Saved settings: shared folders (folder-picker URIs, or [DownloadsStorage.KEY]
 * for the Download folder), the server name, a stable device ID.
 */
class AppSettings(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var folders: List<String>
        get() = prefs.getString(KEY_FOLDERS, "").orEmpty().split('\n').filter { it.isNotBlank() }
        set(value) = prefs.edit().putString(KEY_FOLDERS, value.distinct().joinToString("\n")).apply()

    /** The name the TV shows. Defaults to the phone's own name, e.g. "Xiaomi 17". */
    var friendlyName: String
        get() = prefs.getString(KEY_NAME, null)?.takeIf { it.isNotBlank() } ?: defaultName()
        set(value) = prefs.edit().putString(KEY_NAME, value.trim()).apply()

    /** Whether we've asked for video access before; after a second "Don't allow" Android stops asking. */
    var askedVideoAccess: Boolean
        get() = prefs.getBoolean(KEY_ASKED_VIDEOS, false)
        set(value) = prefs.edit().putBoolean(KEY_ASKED_VIDEOS, value).apply()

    /** Turn sharing off after this many minutes with nothing played; 0 means never. */
    var idleStopMinutes: Int
        get() = prefs.getInt(KEY_IDLE_STOP, IdleTimer.DEFAULT_MINUTES).takeIf { it in IdleTimer.CHOICES }
            ?: IdleTimer.DEFAULT_MINUTES
        set(value) = prefs.edit().putInt(KEY_IDLE_STOP, value).apply()

    /** Look for a newer version once a day. */
    var checkForUpdates: Boolean
        get() = prefs.getBoolean(KEY_CHECK_UPDATES, true)
        set(value) = prefs.edit().putBoolean(KEY_CHECK_UPDATES, value).apply()

    /** When the last update check succeeded (0 if never). */
    val lastUpdateCheck: Long get() = prefs.getLong(KEY_CHECKED_AT, 0L)

    /** The newest Android release the last check found. */
    val knownRelease: AppRelease?
        get() {
            val version = prefs.getString(KEY_RELEASE_VERSION, null) ?: return null
            val url = prefs.getString(KEY_RELEASE_URL, null) ?: return null
            return AppRelease(version, url)
        }

    fun saveUpdateCheck(release: AppRelease?) {
        prefs.edit()
            .putLong(KEY_CHECKED_AT, System.currentTimeMillis())
            .putString(KEY_RELEASE_VERSION, release?.version)
            .putString(KEY_RELEASE_URL, release?.url)
            .apply()
    }

    val deviceUuid: String
        get() = prefs.getString(KEY_UUID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_UUID, it).apply()
        }

    fun defaultName(): String =
        Settings.Global.getString(appContext.contentResolver, "device_name")?.takeIf { it.isNotBlank() }
            ?: Build.MODEL

    companion object {
        private const val KEY_FOLDERS = "folders"
        private const val KEY_NAME = "friendly_name"
        private const val KEY_UUID = "device_uuid"
        private const val KEY_ASKED_VIDEOS = "asked_video_access"
        private const val KEY_CHECK_UPDATES = "check_for_updates"
        private const val KEY_IDLE_STOP = "idle_stop_minutes"
        private const val KEY_CHECKED_AT = "update_checked_at"
        private const val KEY_RELEASE_VERSION = "newest_release_version"
        private const val KEY_RELEASE_URL = "newest_release_url"
        const val MAX_NAME_LENGTH = 60
    }
}
