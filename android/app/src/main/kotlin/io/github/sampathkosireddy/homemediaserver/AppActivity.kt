package io.github.sampathkosireddy.homemediaserver

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.sampathkosireddy.homemediaserver.ui.AppTheme
import io.github.sampathkosireddy.homemediaserver.ui.MainScreen

/** The app's one screen. The home screen opens it through the launcher entries in the manifest. */
class AppActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // The header is coloured in light and dark mode alike, so the status bar's icons are always white.
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent { AppTheme { MainScreen() } }
    }

    override fun onStart() {
        super.onStart()
        // Runs again whenever the phone switches theme, because that restarts this screen.
        AppIcon.refreshIfThemeChanged(this)
    }
}
