package io.github.sampathkosireddy.homemediaserver.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sampathkosireddy.homemediaserver.AppSettings
import io.github.sampathkosireddy.homemediaserver.AppState
import io.github.sampathkosireddy.homemediaserver.BuildConfig
import io.github.sampathkosireddy.homemediaserver.SafStorage
import io.github.sampathkosireddy.homemediaserver.ShareService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SOURCE_URL = "https://github.com/sampathkosireddy/home-media-server"

/** Connects the screen to the app: settings, the folder picker, and the sharing service. */
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    val storage = remember { SafStorage(context) }
    val status by AppState.status.collectAsStateWithLifecycle()
    var folders by remember { mutableStateOf(settings.folders) }
    var deviceName by remember { mutableStateOf(settings.friendlyName) }
    // Folder names come from the storage provider, so look them up off the main thread.
    val folderUi by produceState(initialValue = folders.map { FolderUi(it, "…", null) }, folders) {
        value = withContext(Dispatchers.IO) {
            folders.map { FolderUi(it, storage.displayName(it), storage.location(it)) }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            settings.folders = settings.folders + uri.toString()
            folders = settings.folders
            AppState.settingsChanged()
        }
    }
    // Sharing works without it; the permission only lets the "Sharing" notification show.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        ShareService.start(context)
    }

    val actions = remember {
        UiActions(
            onStart = {
                if (Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    ShareService.start(context)
                }
            },
            onStop = { ShareService.stop(context) },
            onAddFolder = { picker.launch(null) },
            onRemoveFolder = { key ->
                runCatching {
                    context.contentResolver.releasePersistableUriPermission(Uri.parse(key), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                settings.folders = settings.folders - key
                folders = settings.folders
                AppState.settingsChanged()
            },
            onRename = { name ->
                settings.friendlyName = name
                deviceName = settings.friendlyName
                AppState.settingsChanged()
            },
            onOpenAppSettings = { openAppSettings(context) },
            onOpenSource = { open(context, Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL))) },
        )
    }

    AppContent(UiState(status, deviceName, folderUi, BuildConfig.VERSION_NAME), actions)
}

private fun openAppSettings(context: Context) {
    open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
}

private fun open(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
