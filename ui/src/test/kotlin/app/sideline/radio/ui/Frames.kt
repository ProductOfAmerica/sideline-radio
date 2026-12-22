package app.sideline.radio.ui

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.yield
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** One frame of a 90 Hz screen. */
internal val FRAME = 11.milliseconds

/**
 * A frame clock for animations on the JVM: every frame asked for comes at once, [FRAME] after the one before, so
 * [elapsed] is the time an animation has taken on screen. [drawn] is called after each, where a screen would draw.
 */
internal class Frames(private val drawn: () -> Unit = {}) : MonotonicFrameClock {
    var elapsed = Duration.ZERO
        private set

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        yield()
        elapsed += FRAME
        val result = onFrame(elapsed.inWholeNanoseconds)
        drawn()
        return result
    }
}
