package app.sideline.radio.core

import app.sideline.radio.data.scores.Frame
import app.sideline.radio.data.scores.SocketEvent
import app.sideline.radio.data.scores.ZlibInflater
import app.sideline.radio.data.scores.parseFrame
import app.sideline.radio.sync.AtomicMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Carries out the [Core]'s [ScoreStep]s through [transport], in [scope], and [post]s what comes of each try as
 * [ScoreEvent.OnAttempt]s, at the time [clock] gives as it comes: its socket opening, each message read as a frame (its
 * changes inflated by [zlib]), its end, and the checkpoints fetched for it. What a try started runs until the core drops the try.
 */
class ScoreLink(private val transport: ScoreTransport, private val zlib: ZlibInflater, private val scope: CoroutineScope, private val clock: Clock, private val post: (CoreEvent) -> Unit) {
    // Touched by perform only, so from the core's loop.
    private val tries = mutableMapOf<Int, CoroutineScope>()

    // The socket each try opened, until the core drops or cancels it. Set from the transport's threads.
    private val sockets = AtomicMap<Int, TransportSocket>()

    /** Called from the [Core]'s loop only, so never twice at once. */
    fun perform(step: ScoreStep) {
        when (step) {
            is ScoreStep.Connect -> connect(step.attempt)
            is ScoreStep.Send -> checkNotNull(sockets[step.attempt]) { "a send with no socket open" }.send(step.text)
            is ScoreStep.Fetch -> fetch(step.attempt, step.checkpoint)
            is ScoreStep.Drop -> drop(step)
            is ScoreStep.Cancel -> sockets.remove(step.attempt)?.cancel()
            is ScoreStep.Lost -> Unit
        }
    }

    private fun connect(attempt: Int) {
        val trying = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext.job))
        tries[attempt] = trying
        trying.launch {
            try {
                transport.connect(Heard(attempt))
            } catch (exception: IOException) {
                post(attempt, SocketEvent.Ended(exception.reason(), clock.now()))
            }
        }
    }

    private fun fetch(attempt: Int, checkpoint: Frame.Checkpoint) {
        val trying = checkNotNull(tries[attempt]) { "a fetch with no connection" }
        trying.launch {
            val event = try {
                SocketEvent.CheckpointRead(checkpoint, transport.checkpoint(checkpoint.url), clock.now())
            } catch (exception: IOException) {
                SocketEvent.CheckpointFailed(checkpoint, exception.reason(), clock.now())
            }
            post(attempt, event)
        }
    }

    private fun drop(step: ScoreStep.Drop) {
        val attempt = step.attempt ?: return
        tries.remove(attempt)?.cancel()
        val socket = sockets.remove(attempt)
        // A connection that failed is let go at once; one no longer wanted is closed as the protocol asks.
        if (step.retryAfter == null) socket?.close() else socket?.cancel()
    }

    /** Why the transport failed, as its message says ([ScoreTransport]); its kind when it says nothing. */
    private fun IOException.reason(): String = message ?: javaClass.simpleName

    private fun post(attempt: Int, event: SocketEvent) {
        post(ScoreEvent.OnAttempt(attempt, event))
    }

    /** Hands what the socket of try [attempt] does to the core, from the transport's threads. */
    private inner class Heard(private val attempt: Int) : TransportListener {
        override fun opened(socket: TransportSocket) {
            // Before the core hears of it, which sends on it next.
            sockets[attempt] = socket
            post(attempt, SocketEvent.Opened(clock.now()))
        }

        override fun message(text: String) {
            post(attempt, SocketEvent.Arrived(parseFrame(text, zlib), clock.now()))
        }

        override fun ended(reason: String) {
            post(attempt, SocketEvent.Ended(reason, clock.now()))
        }
    }
}
