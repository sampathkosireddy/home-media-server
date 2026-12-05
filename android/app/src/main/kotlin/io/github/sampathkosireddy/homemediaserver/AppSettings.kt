package io.github.sampathkosireddy.homemediaserver

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.util.UUID

/** Saved settings: shared folders (as folder-picker URIs), the server name, a stable device ID. */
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
        const val MAX_NAME_LENGTH = 60
    }
}
