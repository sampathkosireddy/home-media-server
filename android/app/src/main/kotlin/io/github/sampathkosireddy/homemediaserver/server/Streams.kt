package io.github.sampathkosireddy.homemediaserver.server

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** One row of "Streaming now": a device playing a file. */
data class StreamSession(
    val clientIp: String,
    val player: String,
    val fileName: String,
    val percent: Int?,
    val active: Boolean,
)

fun guessPlayer(userAgent: String): String {
    val ua = userAgent.lowercase()
    for ((needle, name) in listOf(
        "vlc" to "VLC", "kodi" to "Kodi", "nova" to "Nova", "archos" to "Nova",
        "exoplayer" to "ExoPlayer", "mxplayer" to "MX Player",
    )) {
        if (needle in ua) return name
    }
    return if (userAgent.isBlank()) "Unknown player" else userAgent.substringBefore(' ').take(40)
}

/** Tracks what's being streamed, for "Streaming now" and keeping the phone awake. */
class StreamRegistry(
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
) {
    companion object {
        /** A paused player may close its connection; keep showing the stream briefly. */
        const val LINGER_MS = 10_000L
        const val FORGET_MS = 120_000L
        /** Small, short reads (players probing a file) aren't logged when they end. */
        const val LOG_MIN_BYTES = 4_000_000L
        const val LOG_MIN_MS = 5_000L
    }

    class Connection(
        val id: Long,
        val clientIp: String,
        val userAgent: String,
        val fileName: String,
        val size: Long,
        @Volatile var position: Long,
        val openedAt: Long,
    ) {
        @Volatile var sent: Long = 0
        @Volatile var open: Boolean = true
        @Volatile var lastActivity: Long = openedAt
    }

    private val ids = AtomicLong()
    private val conns = ConcurrentHashMap<Long, Connection>()

    fun open(clientIp: String, userAgent: String, fileName: String, size: Long, start: Long): Connection {
        val conn = Connection(ids.incrementAndGet(), clientIp, userAgent, fileName, size, start, clock())
        conns[conn.id] = conn
        prune()
        return conn
    }

    fun progress(conn: Connection, bytes: Int) {
        conn.position += bytes
        conn.sent += bytes
        conn.lastActivity = clock()
    }

    fun close(conn: Connection, completed: Boolean) {
        val now = clock()
        val stalled = now - conn.lastActivity
        conn.open = false
        conn.lastActivity = now
        val duration = now - conn.openedAt
        if (conn.sent >= LOG_MIN_BYTES || duration >= LOG_MIN_MS) {
            val pct = if (conn.size > 0) (100 * conn.position / conn.size) else 0
            // "stopped early" means the player hung up or the connection dropped;
            // a long gap since the last data points at the network.
            log("Stream ${if (completed) "finished" else "stopped early"}: ${conn.fileName} to ${conn.clientIp}, " +
                "%.1f MB in %d s, at %d%% of the file, last data %d s before".format(
                    conn.sent / 1e6, duration / 1000, pct, stalled / 1000))
        }
    }

    fun anyActive(): Boolean {
        val now = clock()
        return conns.values.any { it.open || now - it.lastActivity < LINGER_MS }
    }

    /**
     * One row per (device, file). Players open several connections per file
     * (probing the end for an index, re-opening on seek), so group them and use
     * the one that has sent the most for progress.
     */
    fun sessions(): List<StreamSession> {
        val now = clock()
        return conns.values
            .filter { it.open || now - it.lastActivity < LINGER_MS }
            .groupBy { it.clientIp to it.fileName }
            .map { (key, group) ->
                val best = group.maxBy { it.sent }
                StreamSession(
                    clientIp = key.first,
                    player = guessPlayer(best.userAgent),
                    fileName = key.second,
                    percent = if (best.size > 0) (100 * best.position / best.size).toInt().coerceIn(0, 100) else null,
                    active = group.any { it.open },
                )
            }
            .sortedBy { it.fileName }
    }

    private fun prune() {
        val now = clock()
        conns.values.removeIf { !it.open && now - it.lastActivity > FORGET_MS }
    }
}
