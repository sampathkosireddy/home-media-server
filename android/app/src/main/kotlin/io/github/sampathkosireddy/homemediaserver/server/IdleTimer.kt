package io.github.sampathkosireddy.homemediaserver.server

/**
 * Turns sharing off after a while with nothing played. Browsing and playing
 * count as activity ([touch]); the TVs' automatic discovery doesn't, or a TV
 * left on would keep sharing on for ever.
 */
class IdleTimer(private val clock: () -> Long = System::currentTimeMillis) {
    companion object {
        /** The choices in Settings, in minutes; 0 means never. */
        val CHOICES = listOf(0, 30, 60, 120, 240)
        const val DEFAULT_MINUTES = 60

        /** "30 minutes", "1 hour", "2 hours". */
        fun label(minutes: Int): String = when {
            minutes <= 0 -> "Never"
            minutes % 60 != 0 -> "$minutes minutes"
            minutes == 60 -> "1 hour"
            else -> "${minutes / 60} hours"
        }
    }

    @Volatile private var lastActivity = clock()

    /** Something happened: start counting again. */
    fun touch() {
        lastActivity = clock()
    }

    /** When sharing turns off if nothing happens, or null if it never will. */
    fun stopsAt(minutes: Int): Long? = if (minutes <= 0) null else lastActivity + minutes * 60_000L

    fun expired(minutes: Int): Boolean = minutes > 0 && clock() >= lastActivity + minutes * 60_000L
}
