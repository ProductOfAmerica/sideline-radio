package app.sideline.radio.playback

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * How much later than the score feed the newest audio of a stream is, by the domain that serves it: what the station's
 * way to the server takes, which nothing in the stream tells. Measured with tools/score_sync.py on 2026-12-22: on five
 * leanstream.co stations the call of a score came 13 to 25 s after the feed had it (medians), 8 to 9 s of which the
 * player held, and on one of streamon.fm 62 s after it, 32 s of which the player held. Each is set above its median, as a
 * score that shows after its call is better than one that gives it away. One station of securenetsystems.net was on time.
 */
private val LATE_BY_DOMAIN = mapOf("leanstream.co" to 20.seconds, "streamon.fm" to 35.seconds)

/** How much later than the score feed the newest audio [host] serves is: zero where it is not late, or never measured. */
internal fun lateAudio(host: String?): Duration = LATE_BY_DOMAIN.entries.firstOrNull { (domain, _) -> host == domain || host?.endsWith(".$domain") == true }?.value ?: Duration.ZERO
