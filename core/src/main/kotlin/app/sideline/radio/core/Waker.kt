package app.sideline.radio.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Carries out the [Core]'s [CoreStep.WakeAt]s: waits in [scope] until the moment named, by [clock], then [post]s
 * [SurfaceEvent.Woke]. A newer step replaces the wait. The one place the wall clock is waited on, for what surfaces show
 * and for the live scores' waits.
 */
class Waker(private val scope: CoroutineScope, private val clock: Clock, private val post: (CoreEvent) -> Unit) {
    private var waiting: Job? = null

    /** Called from the [Core]'s loop only, so never twice at once. */
    fun perform(step: CoreStep.WakeAt) {
        waiting?.cancel()
        waiting = step.at?.let { at ->
            scope.launch {
                // A millisecond more, as the wait is counted in whole ones and must not end before the change.
                delay((at - clock.now()).inWholeMilliseconds + 1)
                post(SurfaceEvent.Woke)
            }
        }
    }
}
