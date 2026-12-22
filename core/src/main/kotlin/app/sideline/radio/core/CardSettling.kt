package app.sideline.radio.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What a receiver asks of the score cards, done once it is kept on this device: Android keeps the receiver alive until then. */
class CardSettling(private val core: Core, private val snapshots: Snapshots, private val scope: CoroutineScope) {

    /** Stops following [contentUid], and calls [done] once that is written. */
    fun unfollow(contentUid: String, done: () -> Unit) {
        val unfollowed = ScoreCardEvent.Unfollowed(contentUid)
        // At once, before the snapshot is read in a process just started, so that its card is not posted again.
        core.post(unfollowed)
        scope.launch {
            core.restored()
            // Changes nothing. Once it is applied the loop has carried out the steps of those before, so the write is queued.
            core.after(unfollowed)
            snapshots.written()
            done()
        }
    }

    /** Calls [start] when a followed game needs the game-time service, once what that is read from is in, then [done]. */
    fun resume(start: () -> Unit, done: () -> Unit) {
        scope.launch {
            val read = core.state.first { state -> state.snapshot != null && state.choices.switches != null && state.reminders.exact != null }
            if (scoreCardsRun(read)) start()
            done()
        }
    }
}
