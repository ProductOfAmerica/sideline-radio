package app.sideline.radio.ui.components

import app.sideline.radio.rules.invalidTransition

/** Where a pull to refresh is: what the finger has pulled, or the refresh it asked for running. */
internal sealed interface Pull {
    data object Idle : Pull

    /** [distance] is the pull so far in pixels, after the resistance; always more than 0. */
    data class Pulling(val distance: Float) : Pull
    data object Refreshing : Pull
}

internal sealed interface PullEvent {
    /** The pull grows or shrinks [by] pixels. */
    data class Dragged(val by: Float) : PullEvent

    /** A refresh asked for without a pull, as by a screen reader. */
    data object Asked : PullEvent

    /** The finger lifted. A pull of at least [threshold] pixels refreshes. */
    data class Released(val threshold: Float) : PullEvent
    data object Finished : PullEvent
}

internal fun Pull.next(event: PullEvent): Pull = when (this) {
    is Pull.Idle -> nextWhileIdle(event)
    is Pull.Pulling -> continued(event)
    is Pull.Refreshing -> nextWhileRefreshing(event)
}

/** Whether going on to [next] takes the pull over [threshold] pixels, where letting go comes to mean a refresh. */
internal fun Pull.crosses(threshold: Float, next: Pull): Boolean = !reaches(threshold) && next.reaches(threshold)

private fun Pull.reaches(threshold: Float): Boolean = this is Pull.Pulling && distance >= threshold

private fun Pull.Idle.nextWhileIdle(event: PullEvent): Pull = when (event) {
    // Only a drag down starts a pull; one that rounds to nothing leaves it idle.
    is PullEvent.Dragged -> if (event.by > 0f) Pull.Pulling(event.by) else Pull.Idle

    // Every lift of the finger, also when the list simply scrolled.
    is PullEvent.Released -> Pull.Idle

    PullEvent.Asked -> Pull.Refreshing

    PullEvent.Finished -> invalidTransition(this, event)
}

private fun Pull.Refreshing.nextWhileRefreshing(event: PullEvent): Pull = when (event) {
    is PullEvent.Dragged -> invalidTransition(this, event)

    // A scroll or fling of the list while it refreshes.
    is PullEvent.Released -> Pull.Refreshing

    PullEvent.Asked -> Pull.Refreshing

    PullEvent.Finished -> Pull.Idle
}

private fun pulledTo(distance: Float): Pull = if (distance > 0f) Pull.Pulling(distance) else Pull.Idle

private fun Pull.Pulling.continued(event: PullEvent): Pull = when (event) {
    is PullEvent.Dragged -> pulledTo(distance + event.by)
    is PullEvent.Released -> if (reaches(event.threshold)) Pull.Refreshing else Pull.Idle
    PullEvent.Asked -> Pull.Refreshing
    PullEvent.Finished -> invalidTransition(this, event)
}
