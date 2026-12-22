package app.sideline.radio.playback

import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** How often the playing game's stream is sampled. */
internal val EAR_SAMPLE: Duration = 1.seconds

// Until a live window has listed one more segment, the most seen can be short by one: a 6 s segment (Apple's
// recommendation) and a late reload. A radio stream's opening burst was in within 2 s (measured 2026-12-22).
internal val EAR_SETTLE: Duration = 8.seconds

// Several segments and reloads, so a live window's peak is always within it.
internal val EAR_SPAN: Duration = 30.seconds

/**
 * How far the ear is behind the newest audio, from samples taken while the stream plays: the most of the last
 * [EAR_SPAN], as a live window gains a whole segment at a time, rounded up to a second, so that a change shows no
 * sooner than it is heard and the core is told only as it moves a second. Not thread safe.
 */
internal class EarLagMeter {
    private var first: Instant? = null
    private val samples = ArrayDeque<Pair<Instant, Duration>>()

    /** Forgets every sample: after a stop, a seek, another item or a new connection. */
    fun reset() {
        first = null
        samples.clear()
    }

    /** Takes [unplayed], sampled at [at]; null until samples span [EAR_SETTLE]. */
    fun sample(at: Instant, unplayed: Duration): Duration? {
        val since = first ?: at.also { first = at }
        samples.addLast(at to unplayed)
        while (samples.first().first < at - EAR_SPAN) samples.removeFirst()
        if (at - since < EAR_SETTLE) return null
        return ceil(samples.maxOf { (_, behind) -> behind } / 1.seconds).toLong().seconds
    }
}
