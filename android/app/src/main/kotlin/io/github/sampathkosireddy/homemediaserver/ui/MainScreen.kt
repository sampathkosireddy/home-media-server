package io.github.sampathkosireddy.homemediaserver.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sampathkosireddy.homemediaserver.AppIcon
import io.github.sampathkosireddy.homemediaserver.AppSettings
import io.github.sampathkosireddy.homemediaserver.AppState
import io.github.sampathkosireddy.homemediaserver.BuildConfig
import io.github.sampathkosireddy.homemediaserver.DownloadsStorage
import io.github.sampathkosireddy.homemediaserver.PhoneStorage
import io.github.sampathkosireddy.homemediaserver.ShareService
import io.github.sampathkosireddy.homemediaserver.UpdateChecker
import io.github.sampathkosireddy.homemediaserver.Updates
import io.github.sampathkosireddy.homemediaserver.VideoAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

private const val SOURCE_URL = "https://github.com/sampathkosireddy/home-media-server"

/** Connects the screen to the app: settings, the folder picker, permissions, and the sharing service. */
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val settings = remember { AppSettings(context) }
    val storage = remember { PhoneStorage(context) }
    val status by AppState.status.collectAsStateWithLifecycle()
    var folders by remember { mutableStateOf(settings.folders) }
    var deviceName by remember { mutableStateOf(settings.friendlyName) }
    var idleMinutes by remember { mutableIntStateOf(settings.idleStopMinutes) }
    var appIcon by remember { mutableStateOf(AppIcon.current(context)) }
    // Video access can be changed in Android's settings while we're away, so look again on return.
    var refreshes by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshes++ }
    // Folder names come from the storage provider, so look them up off the main thread.
    val folderUi by produceState(
        initialValue = folders.map { FolderUi(it, "…", null, isDownloads = it == DownloadsStorage.KEY) },
        folders, refreshes,
    ) {
        value = withContext(Dispatchers.IO) {
            val access = DownloadsStorage.access(context)
            folders.map { key ->
                val downloads = key == DownloadsStorage.KEY
                FolderUi(key, storage.displayName(key), storage.location(key),
                    isDownloads = downloads, videoAccess = if (downloads) access else VideoAccess.ALL)
            }
        }
    }

    // -- updates: what GitHub's newest Android release is, checked at most once a day
    val checker = remember { UpdateChecker(context) }
    val scope = rememberCoroutineScope()
    var autoCheck by remember { mutableStateOf(settings.checkForUpdates) }
    var newestRelease by remember { mutableStateOf(settings.knownRelease) }
    var checkedAt by remember { mutableLongStateOf(settings.lastUpdateCheck) }
    var checking by remember { mutableStateOf(false) }

    fun checkForUpdates(manual: Boolean) {
        if (checking) return
        checking = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { checker.check() } }
            checking = false
            result.onSuccess { newest ->
                newestRelease = newest
                checkedAt = settings.lastUpdateCheck
                if (manual && (newest == null || !Updates.isNewer(newest.version, BuildConfig.VERSION_NAME))) {
                    toast(context, "You have the newest version")
                }
            }.onFailure {
                if (manual) toast(context, "Couldn't reach GitHub. Try again later.")
            }
        }
    }

    fun checkIfDue() {
        val age = System.currentTimeMillis() - settings.lastUpdateCheck
        if (settings.checkForUpdates && (age >= Updates.CHECK_EVERY_MS || age < 0)) checkForUpdates(manual = false)
    }
    LaunchedEffect(Unit) { checkIfDue() }

    val available = newestRelease?.takeIf { Updates.isNewer(it.version, BuildConfig.VERSION_NAME) }
    val update = UpdateUi(available = available, upToDate = checkedAt > 0 && available == null,
        checking = checking, autoCheck = autoCheck)

    fun addFolder(key: String) {
        settings.folders = settings.folders + key
        folders = settings.folders
        AppState.settingsChanged()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            addFolder(uri.toString())
        }
    }
    val videoPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        settings.askedVideoAccess = true
        if (DownloadsStorage.access(context) == VideoAccess.NONE) {
            toast(context, "Download needs access to your videos")
        } else {
            addFolder(DownloadsStorage.KEY)  // also tells a running server that more videos are visible
        }
        refreshes++
    }
    // Sharing works without it; the permission only lets the "Sharing" notification show.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        ShareService.start(context)
    }

    /**
     * After two "Don't allow"s Android stops asking, and the request fails
     * without showing anything. Then the only way is the app's settings page.
     */
    fun videoAccessBlocked(): Boolean {
        val activity = context.findActivity()
        return settings.askedVideoAccess &&
            DownloadsStorage.access(context) == VideoAccess.NONE &&
            DownloadsStorage.permissions.none { activity?.shouldShowRequestPermissionRationale(it) == true }
    }

    fun sendToVideoSettings() {
        val name = when {
            Build.VERSION.SDK_INT >= 33 -> "Photos and videos"
            Build.VERSION.SDK_INT >= 30 -> "Files and media"
            else -> "Storage"
        }
        toast(context, "In Permissions, allow “$name”")
        openAppSettings(context)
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
            onAddDownloads = {
                when {
                    DownloadsStorage.KEY in settings.folders -> Unit
                    DownloadsStorage.access(context) != VideoAccess.NONE -> addFolder(DownloadsStorage.KEY)
                    videoAccessBlocked() -> {
                        // Add it now so its row is waiting, with the fix, when they come back.
                        addFolder(DownloadsStorage.KEY)
                        sendToVideoSettings()
                    }
                    else -> videoPermission.launch(DownloadsStorage.permissions)
                }
            },
            onFixVideoAccess = {
                if (videoAccessBlocked()) sendToVideoSettings() else videoPermission.launch(DownloadsStorage.permissions)
            },
            onRemoveFolder = { key ->
                if (key != DownloadsStorage.KEY) {
                    runCatching {
                        context.contentResolver.releasePersistableUriPermission(Uri.parse(key), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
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
            onGetUpdate = {
                // The browser downloads the APK; installing it over this app keeps all settings.
                newestRelease?.url?.takeIf { it.startsWith(Updates.RELEASES_PAGE) }?.let {
                    open(context, Intent(Intent.ACTION_VIEW, Uri.parse(it)))
                }
            },
            onCheckUpdates = { checkForUpdates(manual = true) },
            onAppIconChange = { icon ->
                AppIcon.choose(context, icon)
                appIcon = AppIcon.current(context)
            },
            onIdleChange = { minutes ->
                settings.idleStopMinutes = minutes
                idleMinutes = minutes
                AppState.settingsChanged()  // the running service starts counting again
            },
            onAutoCheckChange = { on ->
                settings.checkForUpdates = on
                autoCheck = on
                checkIfDue()
            },
        )
    }

    // "11:30 pm" or "23:30", as the phone shows times.
    val stopsAt = status.stopsAt?.let { DateFormat.getTimeFormat(context).format(Date(it)) }
    // Battery saver can be changed in Android's settings while we're away, so look again on return.
    val batteryFree = remember(refreshes) {
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName)
    }
    AppContent(UiState(status, deviceName, folderUi, BuildConfig.VERSION_NAME, update, idleMinutes, stopsAt, appIcon, batteryFree), actions)
}

private fun openAppSettings(context: Context) {
    open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
}

private fun open(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun toast(context: Context, text: String) {
    Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
