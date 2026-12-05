package io.github.sampathkosireddy.homemediaserver.dlna

import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** The phone's address on the LAN (Wi-Fi), and the interface it's on. */
data class LanAddress(val ip: Inet4Address, val iface: NetworkInterface?)

/** SSDP message formats (same as the Windows app's ssdp.py). */
object SsdpMessages {
    const val ADDR = "239.255.255.250"
    const val PORT = 1900
    const val MAX_AGE = 1800

    private val DATE = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)

    fun httpDate(): String = ZonedDateTime.now(ZoneOffset.UTC).format(DATE)

    /** (start line, {UPPERCASE header: value}). */
    fun parse(text: String): Pair<String, Map<String, String>> {
        val lines = if ("\r\n" in text) text.split("\r\n") else text.split("\n")
        val headers = mutableMapOf<String, String>()
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon > 0) headers[line.substring(0, colon).trim().uppercase()] = line.substring(colon + 1).trim()
        }
        return lines.first().trim() to headers
    }

    /** (NT/ST, USN) pairs this device advertises. */
    fun targets(deviceUuid: String): List<Pair<String, String>> {
        val udn = "uuid:$deviceUuid"
        return listOf(
            "upnp:rootdevice" to "$udn::upnp:rootdevice",
            udn to udn,
            DEVICE_TYPE to "$udn::$DEVICE_TYPE",
            CDS_TYPE to "$udn::$CDS_TYPE",
            CMS_TYPE to "$udn::$CMS_TYPE",
        )
    }

    fun matching(st: String, deviceUuid: String): List<Pair<String, String>> {
        val all = targets(deviceUuid)
        return if (st == "ssdp:all") all else all.filter { it.first == st }
    }

    fun searchResponse(st: String, usn: String, location: String, server: String): String =
        "HTTP/1.1 200 OK\r\n" +
            "CACHE-CONTROL: max-age=$MAX_AGE\r\n" +
            "DATE: ${httpDate()}\r\n" +
            "EXT:\r\n" +
            "LOCATION: $location\r\n" +
            "SERVER: $server\r\n" +
            "ST: $st\r\n" +
            "USN: $usn\r\n" +
            "Content-Length: 0\r\n\r\n"

    fun notify(nt: String, usn: String, location: String?, alive: Boolean, server: String): String {
        val lines = mutableListOf("NOTIFY * HTTP/1.1", "HOST: $ADDR:$PORT")
        if (alive) lines += listOf("CACHE-CONTROL: max-age=$MAX_AGE", "LOCATION: $location", "SERVER: $server")
        lines += listOf("NT: $nt", "NTS: ${if (alive) "ssdp:alive" else "ssdp:byebye"}", "USN: $usn")
        return lines.joinToString("\r\n") + "\r\n\r\n"
    }

    /**
     * The replies to send for one received packet: (MX seconds, messages), or
     * null if it isn't an M-SEARCH for something we are.
     */
    fun replies(packet: String, deviceUuid: String, location: String, server: String): Pair<Int, List<String>>? {
        val (startLine, headers) = parse(packet)
        if (!startLine.uppercase().startsWith("M-SEARCH")) return null
        if (headers["MAN"]?.trim('"') != "ssdp:discover") return null
        val st = headers["ST"] ?: return null
        val targets = matching(st, deviceUuid)
        if (targets.isEmpty()) return null
        val mx = (headers["MX"]?.toIntOrNull() ?: 1).coerceIn(1, 5)
        // For ssdp:all each reply carries the specific target as ST.
        return mx to targets.map { (nt, usn) -> searchResponse(if (st == "ssdp:all") nt else st, usn, location, server) }
    }
}

/**
 * Answers "who's out there?" multicasts so players find this phone on their own:
 * listens on UDP 239.255.255.250:1900, replies to M-SEARCH, and announces itself
 * with NOTIFY ssdp:alive (ssdp:byebye on stop).
 */
class SsdpServer(
    private val deviceUuid: String,
    private val httpPort: () -> Int,
    private val serverHeader: String,
    private val address: () -> LanAddress?,
    private val log: (String) -> Unit = {},
) {
    companion object {
        const val ANNOUNCE_INTERVAL_MS = 120_000L
        const val CHECK_INTERVAL_MS = 15_000L
    }

    @Volatile private var socket: MulticastSocket? = null
    @Volatile private var running = false
    private var joined: LanAddress? = null
    private val threads = mutableListOf<Thread>()
    private var replies: ScheduledExecutorService? = null
    private val group: InetAddress = InetAddress.getByName(SsdpMessages.ADDR)
    @Volatile private var stopped = java.util.concurrent.CountDownLatch(1)

    fun location(ip: InetAddress): String = "http://${ip.hostAddress}:${httpPort()}${Descriptions.DESCRIPTION_PATH}"

    @Synchronized
    fun start() {
        if (running) return
        val s = MulticastSocket(null).apply {
            reuseAddress = true
            bind(InetSocketAddress(SsdpMessages.PORT))
            soTimeout = 1000
        }
        socket = s
        stopped = java.util.concurrent.CountDownLatch(1)
        running = true
        replies = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "ssdp-reply").apply { isDaemon = true } }
        joinGroup()
        threads.clear()
        threads += Thread(::receiveLoop, "ssdp-recv").apply { isDaemon = true; start() }
        threads += Thread(::announceLoop, "ssdp-announce").apply { isDaemon = true; start() }
        log("SSDP listening on ${SsdpMessages.ADDR}:${SsdpMessages.PORT} (${joined?.ip?.hostAddress ?: "no network"})")
    }

    @Synchronized
    fun stop() {
        if (!running) return
        sendNotify(alive = false)
        running = false
        stopped.countDown()
        runCatching { socket?.close() }
        threads.forEach { it.join(3000) }
        replies?.shutdownNow()
        socket = null
        joined = null
    }

    /** Say goodbye and hello again (after a rename or a network change). */
    fun reannounce() {
        sendNotify(alive = false)
        Thread.sleep(200)
        sendNotify(alive = true)
    }

    private val joinLock = Any()

    /** Join the multicast group on the current interface; true if that changed. */
    private fun joinGroup(): Boolean {
        synchronized(joinLock) {
            val s = socket ?: return false
            val addr = address()
            if (addr == joined) return false
            joined?.let { old -> runCatching { s.leaveGroup(InetSocketAddress(group, SsdpMessages.PORT), old.iface) } }
            joined = null
            if (addr != null) {
                try {
                    s.joinGroup(InetSocketAddress(group, SsdpMessages.PORT), addr.iface)
                    joined = addr
                } catch (e: Exception) {
                    log("Couldn't join the SSDP group on ${addr.ip.hostAddress}: $e")
                }
            }
            return true
        }
    }

    private fun receiveLoop() {
        val buf = ByteArray(8192)
        while (running) {
            val s = socket ?: break
            val packet = DatagramPacket(buf, buf.size)
            try {
                s.receive(packet)
            } catch (e: SocketTimeoutException) {
                continue
            } catch (e: Exception) {
                if (!running) break
                Thread.sleep(500)
                continue
            }
            try {
                handle(String(packet.data, packet.offset, packet.length, Charsets.UTF_8), packet.socketAddress)
            } catch (e: Exception) {
                log("Bad SSDP packet from ${packet.socketAddress}: $e")  // never let one packet kill discovery
            }
        }
    }

    private fun handle(text: String, from: java.net.SocketAddress) {
        val addr = address() ?: return
        val (mx, messages) = SsdpMessages.replies(text, deviceUuid, location(addr.ip), serverHeader) ?: return
        val delayMs = Random.nextLong(0, minOf(mx, 2) * 500L + 1)
        replies?.schedule({
            val s = socket ?: return@schedule
            for (m in messages) {
                val bytes = m.toByteArray(Charsets.UTF_8)
                runCatching { s.send(DatagramPacket(bytes, bytes.size, from)) }
            }
        }, delayMs, TimeUnit.MILLISECONDS)
    }

    private fun announceLoop() {
        sendNotify(alive = true)
        if (!pause(1000)) return
        sendNotify(alive = true)  // UDP is lossy: say it twice at startup
        var last = System.currentTimeMillis()
        while (pause(CHECK_INTERVAL_MS)) {
            val changed = joinGroup()
            if (changed || System.currentTimeMillis() - last > ANNOUNCE_INTERVAL_MS) {
                sendNotify(alive = true)
                last = System.currentTimeMillis()
            }
        }
    }

    /** Sleep, waking early on stop; false once stopped. */
    private fun pause(ms: Long): Boolean {
        if (running) stopped.await(ms, TimeUnit.MILLISECONDS)
        return running
    }

    private fun sendNotify(alive: Boolean) {
        val addr = address() ?: return
        try {
            MulticastSocket(InetSocketAddress(addr.ip, 0)).use { s ->
                addr.iface?.let { s.networkInterface = it }
                s.timeToLive = 2
                val location = location(addr.ip)
                for ((nt, usn) in SsdpMessages.targets(deviceUuid)) {
                    val bytes = SsdpMessages.notify(nt, usn, location, alive, serverHeader).toByteArray(Charsets.UTF_8)
                    s.send(DatagramPacket(bytes, bytes.size, group, SsdpMessages.PORT))
                }
            }
        } catch (e: Exception) {
            log("NOTIFY on ${addr.ip.hostAddress} failed: $e")
        }
    }
}
