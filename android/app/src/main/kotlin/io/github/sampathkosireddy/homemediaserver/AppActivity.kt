package io.github.sampathkosireddy.homemediaserver

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.sampathkosireddy.homemediaserver.ui.AppTheme
import io.github.sampathkosireddy.homemediaserver.ui.MainScreen

/** The app's one screen. The home screen opens it through the launcher entries in the manifest. */
class AppActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { MainScreen() } }
    }

    override fun onStart() {
        super.onStart()
        // Runs again whenever the phone switches theme, because that restarts this screen.
        AppIcon.refreshIfThemeChanged(this)
    }
}
