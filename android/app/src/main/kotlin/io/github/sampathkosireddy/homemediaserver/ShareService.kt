package io.github.sampathkosireddy.homemediaserver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.sampathkosireddy.homemediaserver.dlna.Library
import io.github.sampathkosireddy.homemediaserver.dlna.SsdpServer
import io.github.sampathkosireddy.homemediaserver.server.HttpServer
import io.github.sampathkosireddy.homemediaserver.server.IdleTimer
import io.github.sampathkosireddy.homemediaserver.server.LanHandler
import io.github.sampathkosireddy.homemediaserver.server.ServerInfo
import io.github.sampathkosireddy.homemediaserver.server.StreamRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Serves the TV while sharing is on: the HTTP server, SSDP discovery, and the
 * locks that keep Wi-Fi and the CPU going with the screen off. Runs as a
 * foreground service (with its "Sharing to your TV" notification) so Android
 * doesn't stop it in the middle of a movie.
 */
class ShareService : Service() {
    companion object {
        private const val TAG = "HomeMediaServer"
        private const val ACTION_START = "io.github.sampathkosireddy.homemediaserver.START"
        private const val ACTION_STOP = "io.github.sampathkosireddy.homemediaserver.STOP"
        private const val CHANNEL_ID = "sharing"
        private const val NOTIFICATION_ID = 1
        private const val STOPPED_NOTIFICATION_ID = 2
        const val PREFERRED_PORT = 8200
        /** Release the wake lock this long after the last stream ends. */
        private const val IDLE_RELEASE_MS = 60_000L
        private const val WAKE_LOCK_TIMEOUT_MS = 15 * 60_000L

        fun start(context: Context) {
            context.startForegroundService(Intent(context, ShareService::class.java).setAction(ACTION_START))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ShareService::class.java).setAction(ACTION_STOP))
        }

        fun log(message: String) {
            Log.i(TAG, message)
        }
    }

    private var scope: CoroutineScope? = null
    private lateinit var settings: AppSettings
    private lateinit var storage: PhoneStorage
    private lateinit var wifi: WifiWatcher
    private val streams = StreamRegistry(log = ::log)
    private val idle = IdleTimer()
    private var http: HttpServer? = null
    private var ssdp: SsdpServer? = null
    @Volatile private var library: Library? = null
    private val updateId = AtomicInteger(1)
    @Volatile private var port = -1
    private var multicastLock: WifiManager.MulticastLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotificationText: String? = null
    private val icons = mutableMapOf<Int, ByteArray?>()

    private val info = object : ServerInfo {
        override val appName get() = getString(R.string.app_name)
        override val version get() = BuildConfig.VERSION_NAME
        override val friendlyName get() = settings.friendlyName
        override val deviceUuid get() = settings.deviceUuid
        override val library get() = this@ShareService.library ?: Library(emptyList(), storage)
        override val updateId get() = this@ShareService.updateId.get()
        override fun icon(size: Int): ByteArray? = synchronized(icons) {
            icons.getOrPut(size) { runCatching { assets.open("icon-$size.png").use { it.readBytes() } }.getOrNull() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        settings = AppSettings(this)
        storage = PhoneStorage(this)
        wifi = WifiWatcher(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Sharing", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while your TV can reach this phone"
                setShowBadge(false)
            }
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSharing()
            stopSelf()
            return START_NOT_STICKY
        }
        // Android requires startForeground() promptly after startForegroundService().
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification("Starting…"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        if (scope == null) startSharing()
        return START_STICKY
    }

    override fun onDestroy() {
        stopSharing()
        super.onDestroy()
    }

    private fun startSharing() {
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = s
        idle.touch()
        getSystemService(NotificationManager::class.java).cancel(STOPPED_NOTIFICATION_ID)
        acquireNetworkLocks()
        wifi.start()
        rebuildLibrary()
        s.launch {
            val started = withContext(Dispatchers.IO) { startServers() }
            if (!started) {
                stopSharing()
                AppState.update(AppState.Status(running = false, error = "Couldn't start sharing"))
                stopSelf()
                return@launch
            }
            log("Sharing on port $port as \"${settings.friendlyName}\"")
            refreshLoop()
        }
        s.launch {
            AppState.settingsChanged.collect {
                idle.touch()  // changing a setting counts as using the app
                rebuildLibrary()
                updateId.incrementAndGet()
                withContext(Dispatchers.IO) { runCatching { ssdp?.reannounce() } }  // the name may have changed
                refreshStatus()
            }
        }
        s.launch {
            // On a new network, say hello right away rather than at the next periodic check.
            wifi.address.drop(1).collect { addr ->
                if (addr != null) withContext(Dispatchers.IO) { runCatching { ssdp?.reannounce() } }
                refreshStatus()
            }
        }
    }

    private fun startServers(): Boolean {
        val server = HttpServer(LanHandler(info, streams, ::log, onActivity = idle::touch), maxThreads = 24,
            serverHeader = "Android UPnP/1.0 HomeMediaServer/${BuildConfig.VERSION_NAME}", log = ::log)
        // Prefer a fixed port so the address stays the same; fall back to any free one.
        port = (listOf(PREFERRED_PORT) + (PREFERRED_PORT + 1..PREFERRED_PORT + 9) + listOf(0))
            .firstNotNullOfOrNull { p -> runCatching { server.start(p) }.getOrNull() } ?: return false
        http = server
        val discovery = SsdpServer(settings.deviceUuid, { port },
            "Android UPnP/1.0 HomeMediaServer/${BuildConfig.VERSION_NAME}", { wifi.address.value }, ::log)
        try {
            discovery.start()
            ssdp = discovery
        } catch (e: Exception) {
            log("SSDP failed to start: $e")  // still reachable by address, just not found automatically
        }
        return true
    }

    private fun stopSharing() {
        val s = scope ?: return
        scope = null
        s.cancel()
        val discovery = ssdp
        val server = http
        ssdp = null
        http = null
        // Stopping sends goodbyes over the network, which can't run on the main thread.
        Thread({
            runCatching { discovery?.stop() }
            runCatching { server?.stop() }
        }, "stop-sharing").start()
        wifi.stop()
        releaseLocks()
        AppState.update(AppState.Status(running = false))
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        log("Sharing stopped")
    }

    private fun rebuildLibrary() {
        val folders = settings.folders
        library = Library(storage.roots(folders), storage)
    }

    private suspend fun refreshLoop() {
        var lastActive = 0L
        while (currentCoroutineContext().isActive) {
            val active = streams.anyActive()
            val now = System.currentTimeMillis()
            if (active) {
                lastActive = now
                idle.touch()
                holdStreamingLocks()
            } else if (now - lastActive > IDLE_RELEASE_MS) {
                releaseStreamingLocks()
            }
            if (idle.expired(settings.idleStopMinutes)) {
                stopBecauseIdle()
                return
            }
            refreshStatus()
            delay(2000)
        }
    }

    private fun refreshStatus() {
        if (scope == null) return
        val addr = wifi.address.value
        val error = when {
            addr == null -> "Join the same Wi-Fi as your TV"
            settings.folders.isEmpty() -> "No folders shared yet"
            else -> null
        }
        AppState.update(AppState.Status(
            running = true,
            address = addr?.let { "${it.ip.hostAddress}:$port" },
            error = error,
            streams = streams.sessions(),
            stopsAt = if (addr != null && !streams.anyActive()) idle.stopsAt(settings.idleStopMinutes) else null,
        ))
        val text = when {
            addr == null -> "Waiting for Wi-Fi"
            else -> "Shows on your TV as “${settings.friendlyName}”"
        }
        if (text != lastNotificationText) {
            lastNotificationText = text
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text))
        }
    }

    /** Nothing was played for the chosen time: turn sharing off, and say why. */
    private fun stopBecauseIdle() {
        val label = IdleTimer.label(settings.idleStopMinutes)
        log("Nothing played for $label; sharing stopped")
        stopSharing()
        AppState.update(AppState.Status(running = false, note = "Turned off after $label with nothing playing"))
        getSystemService(NotificationManager::class.java).notify(STOPPED_NOTIFICATION_ID,
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Stopped sharing")
                .setContentText("Nothing played for $label")
                .setContentIntent(openAppIntent())
                .setAutoCancel(true)
                .build())
        stopSelf()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppIcon.refreshIfThemeChanged(this, newConfig)
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(this, 0,
        Intent(this, AppActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun notification(text: String): Notification {
        val open = openAppIntent()
        val stop = PendingIntent.getService(this, 1,
            Intent(this, ShareService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Sharing to your TV")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    // -- locks ---------------------------------------------------------------

    /** Held while sharing: without it Wi-Fi drops the TV's discovery multicasts. */
    private fun acquireNetworkLocks() {
        val wm = applicationContext.getSystemService(WifiManager::class.java)
        multicastLock = wm.createMulticastLock("HomeMediaServer:discovery").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    /** Held only while something is streaming, to keep the CPU and Wi-Fi at full speed. */
    private fun holdStreamingLocks() {
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HomeMediaServer:streaming")
                .apply { setReferenceCounted(false) }
        }
        wakeLock?.acquire(WAKE_LOCK_TIMEOUT_MS)  // re-acquiring extends the timeout
        if (wifiLock == null) {
            val wm = applicationContext.getSystemService(WifiManager::class.java)
            @Suppress("DEPRECATION")  // still honoured up to Android 13; harmless after
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "HomeMediaServer:streaming")
                .apply { setReferenceCounted(false) }
        }
        if (wifiLock?.isHeld == false) wifiLock?.acquire()
    }

    private fun releaseStreamingLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
    }

    private fun releaseLocks() {
        releaseStreamingLocks()
        runCatching { if (multicastLock?.isHeld == true) multicastLock?.release() }
        multicastLock = null
    }
}
