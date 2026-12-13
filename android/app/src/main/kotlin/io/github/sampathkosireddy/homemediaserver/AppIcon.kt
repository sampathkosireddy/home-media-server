package io.github.sampathkosireddy.homemediaserver

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration

/**
 * The home-screen icons to choose between: the same chair on white, on black, or on whichever
 * suits the phone's theme. Each is a launcher entry in the manifest (an activity-alias);
 * choosing one turns it on and the others off.
 *
 * Android gives an app no way to swap its icon when the phone's theme changes. [MATCH_THEME]
 * gets as close as it can: its background is a colour that differs in dark mode, so the icon is
 * right whenever the home screen draws it afresh, and [refreshIfThemeChanged] asks for that.
 * Home screens differ in whether they listen, which is why the two fixed icons are offered too.
 */
enum class AppIcon(val alias: String, val label: String, val detail: String) {
    // Named for the launcher entry of versions up to 0.3.0, so an icon already on a home screen stays put.
    MATCH_THEME("MainActivity", "Match phone theme", "Follows light or dark mode"),
    LIGHT("LightIcon", "Light", "White background"),
    DARK("DarkIcon", "Dark", "Black background");

    private fun component(context: Context) = ComponentName(context.packageName, "$MANIFEST_NAMESPACE.$alias")

    companion object {
        // Where the manifest's ".MainActivity" and the other entries live. Spelled out, because the
        // release build renames classes, so this class's own package is no guide.
        const val MANIFEST_NAMESPACE = "io.github.sampathkosireddy.homemediaserver"

        /** The manifest entry that [refreshIfThemeChanged] flips. It is not a way into the app. */
        const val NUDGE_ALIAS = "IconNudge"
        private const val KEY_NIGHT = "night"

        /** The icon that is on. Until the user chooses, that is the one the manifest enables. */
        fun current(context: Context): AppIcon {
            val pm = context.packageManager
            return runCatching {
                entries.firstOrNull {
                    pm.getComponentEnabledSetting(it.component(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                }
            }.getOrNull() ?: MATCH_THEME
        }

        /**
         * If the phone has gone between light and dark since last time, ask the home screen to
         * draw the icon again. Home screens redraw an app's icon when told that something in the
         * app changed, so this flips a launcher entry that nothing uses. Only the app itself can
         * do that, so it happens while the app is open or sharing, or the next time it is opened.
         */
        fun refreshIfThemeChanged(context: Context, config: Configuration = context.resources.configuration) {
            val night = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val prefs = context.getSharedPreferences("app_icon", Context.MODE_PRIVATE)
            if (prefs.contains(KEY_NIGHT) && prefs.getBoolean(KEY_NIGHT, false) == night) return
            prefs.edit().putBoolean(KEY_NIGHT, night).apply()
            if (current(context) != MATCH_THEME) return
            runCatching {
                val pm = context.packageManager
                val nudge = ComponentName(context.packageName, "$MANIFEST_NAMESPACE.$NUDGE_ALIAS")
                val on = pm.getComponentEnabledSetting(nudge) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                pm.setComponentEnabledSetting(nudge,
                    if (on) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP)
            }
        }

        /** Returns false if the phone refused the change. */
        fun choose(context: Context, icon: AppIcon): Boolean {
            val pm = context.packageManager
            return runCatching {
                // Turn the new one on first, so the app is never without a launcher entry.
                pm.setComponentEnabledSetting(icon.component(context),
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
                for (other in entries) {
                    if (other != icon) {
                        pm.setComponentEnabledSetting(other.component(context),
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
                    }
                }
            }.isSuccess
        }
    }
}
