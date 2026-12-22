package app.sideline.radio.playback

import android.os.SystemClock
import kotlin.time.AbstractLongTimeSource
import kotlin.time.DurationUnit

/** The reconnect engine's and the sleep timer's clock: time since boot, deep sleep included, which TimeSource.Monotonic leaves out. */
internal object ElapsedRealtime : AbstractLongTimeSource(DurationUnit.MILLISECONDS) {
    override fun read(): Long = SystemClock.elapsedRealtime()
}
