package app.sideline.radio.ui.components

import app.sideline.radio.core.FRESH_FOR
import kotlin.time.Instant

/**
 * When each of a screen's own lists was last answered, for asking again for one that is stale as it comes on screen.
 * The catalog's lists keep this in the core.
 */
internal class Answers<K> {
    private val answeredAt = mutableMapOf<K, Instant>()

    /** [list] was answered at [now]. */
    fun answered(list: K, now: Instant) {
        answeredAt[list] = now
    }

    /** Whether [list] was answered longer than [FRESH_FOR] before [now]; false before its first answer. */
    fun isStale(list: K, now: Instant): Boolean = answeredAt[list]?.let { at -> now - at > FRESH_FOR } == true
}
