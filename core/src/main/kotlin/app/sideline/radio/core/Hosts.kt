package app.sideline.radio.core

/** What runs in the process and attaches to its [Core] while it does. */
enum class Host {
    /** An activity, while it is started. */
    Screen,

    /** The media service, from its creation to its end: for the phone, a car or a headset. */
    Playback,

    /** The game-time service, from its creation to its end. */
    GameTime,

    /** The daily job, while it runs. */
    DailyJob,
}

/**
 * The [Host]s attached, counted: the stop of an activity that finished can come after the next one has started,
 * so a screen stays attached until each has stopped.
 */
data class Hosts(private val counts: Map<Host, Int> = emptyMap()) {
    operator fun contains(host: Host): Boolean = host in counts

    /** With one more [host]. */
    fun attach(host: Host): Hosts = Hosts(counts + (host to (counts[host]?.inc() ?: 1)))

    /** With one [host] fewer, of those attached. */
    fun detach(host: Host): Hosts {
        val count = checkNotNull(counts[host]) { "$host detached with none attached" }
        return Hosts(if (count == 1) counts - host else counts + (host to count - 1))
    }
}

/**
 * Whether a file kept on this device that is old (a list's thumbnail, a car's artwork) may be fetched again with these
 * hosts attached: only while a screen is. With none, the process runs for a widget, an alarm, the daily job, the player
 * or the game-time service, and fetches no such file again of its own.
 */
val Hosts.remakesOldFiles: Boolean get() = Host.Screen in this
