package app.sideline.radio.ui

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.MonotonicFrameClock

// What composing on the JVM takes, with no UI: a Recomposer runs on AtOnce, a Composition applies to NoNodes.

/** A frame clock whose next frame is now. */
internal object AtOnce : MonotonicFrameClock {
    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R = onFrame(0L)
}

/** An applier for a composition that emits no nodes. */
internal object NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit

    override fun insertBottomUp(index: Int, instance: Unit) = Unit

    override fun remove(index: Int, count: Int) = Unit

    override fun move(from: Int, to: Int, count: Int) = Unit

    override fun onClear() = Unit
}
