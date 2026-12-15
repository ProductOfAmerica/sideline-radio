package app.sideline.radio.core

import app.sideline.radio.sync.Counter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The process's one [CoreState] and the loop that changes it: in [scope], each event [post]ed is applied by [reduce],
 * one at a time in the order posted, at the time [clock] gives, and the turn's steps go to [perform] in order. [perform]
 * runs in the loop, so it starts what a step asks for and returns; what that learns comes back as an event.
 */
class Core(private val clock: Clock, scope: CoroutineScope, private val perform: (CoreStep) -> Unit) {
    private val mutableState = MutableStateFlow(CoreState(now = clock.now(), zone = clock.zone()))

    val state: StateFlow<CoreState> = mutableState

    private val posted = Channel<Posted>(Channel.UNLIMITED)
    private val surfaces = Counter()
    private val intents = Counter()

    init {
        scope.launch { for (next in posted) on(next) }
    }

    /** Hands [event] to the loop. From any thread; it never waits. */
    fun post(event: CoreEvent) {
        posted.trySend(Posted(event, applied = null))
    }

    /** As [post], then waits for the loop to apply [event], and returns the state that left: [state]'s value from then on. */
    suspend fun after(event: CoreEvent): CoreState {
        val applied = CompletableDeferred<CoreState>()
        posted.trySend(Posted(event, applied))
        return applied.await()
    }

    /** A number no other surface of this process has: what a surface's [SurfaceEvent]s name it by. */
    fun surface(): Int = surfaces.next().toInt()

    /** A sequence above every one this process has given a play intent or an audio start ([PlayEvent]): taken when the listener asks, so the latest ask wins. */
    fun intent(): Long = intents.next()

    private fun on(posted: Posted) {
        val turn = reduce(mutableState.value, posted.event, clock.now(), clock.zone())
        mutableState.value = turn.state
        posted.applied?.complete(turn.state)
        turn.steps.forEach(perform)
    }

    private data class Posted(val event: CoreEvent, val applied: CompletableDeferred<CoreState>?)
}
