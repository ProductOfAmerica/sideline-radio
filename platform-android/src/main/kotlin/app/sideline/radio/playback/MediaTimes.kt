package app.sideline.radio.playback

import androidx.media3.common.C
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** A time as Media3 gives it, in [milliseconds]; null for its C.TIME_UNSET, a time it does not know. */
internal fun knownTime(milliseconds: Long): Duration? = milliseconds.takeIf { it != C.TIME_UNSET }?.milliseconds
