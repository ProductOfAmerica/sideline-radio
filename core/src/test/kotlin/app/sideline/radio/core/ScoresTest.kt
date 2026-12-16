package app.sideline.radio.core

import app.sideline.radio.core.CoreEvent.PlayerChanged
import app.sideline.radio.core.CoreEvent.SwitchesRead
import app.sideline.radio.core.SurfaceEvent.Woke
import app.sideline.radio.data.scores.Frame
import app.sideline.radio.data.scores.SILENCE
import app.sideline.radio.data.scores.SocketEvent
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.board
import app.sideline.radio.data.scores.feedKey
import app.sideline.radio.data.scores.topicsOf
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The live scores in the core: the tries to connect by number, and their waits as wakes. */
class ScoresTest {

    private val start = CoreState(now = Instant.parse("2026-12-12T20:00:00Z"))

    // Men's basketball from 19:30Z, so due since 18:30Z, played live: its one topic is wanted.
    private val key = checkNotNull(feedKey(sport = "mbball", start = Instant.parse("2026-12-12T19:30:00Z"), home = "okstate", away = "Opponent"))
    private val topic = topicsOf("mbball").single()
    private val played = NowPlaying(loaded("okstate").copy(feedKey = key), status = NowPlaying.Status.Playing, wantsAudio = true)

    private val checkpoint = Frame.Checkpoint(topic, mid = 1, url = "https://fcast.espncdn.com/checkpoint")

    @Test
    fun `what the core wants is followed over one connection, and the board is the socket's`() {
        val trying = firstTry()
        assertEquals(listOf(ScoreStep.Connect(1)), trying.steps)

        val opened = trying.state.after(on(1, SocketEvent.Opened(trying.state.now.plus(1.seconds))))
        assertEquals(ScoreStep.Send(1, """{"op":"C"}"""), opened.steps.first())
        val connected = opened.state.after(on(1, SocketEvent.Arrived(Frame.Connected("sid"), opened.state.now.plus(1.seconds))))
        assertEquals(ScoreStep.Send(1, """{"op":"S","sid":"sid","tc":"$topic"}"""), connected.steps.first())
        assertEquals(TopicState.Waiting, connected.state.board.topics[topic])
        val fetching = connected.state.after(on(1, SocketEvent.Arrived(checkpoint, connected.state.now.plus(1.seconds))))
        assertEquals(ScoreStep.Fetch(1, checkpoint), fetching.steps.first())

        val read = fetching.state.after(on(1, SocketEvent.CheckpointRead(checkpoint, """{"events":[]}""", fetching.state.now.plus(1.seconds))))

        assertEquals(TopicState.Current(emptyList()), read.state.board.topics[topic])
        assertEquals(read.state.scores.socket.board(), read.state.board)
    }

    @Test
    fun `what comes of a try dropped is let go, whatever it is`() {
        val failed = firstFailed()
        assertEquals(ScoreStep.Drop(1, "host: UnknownHostException: Unable to resolve host", retryAfter = 2.seconds), failed.steps.first())
        val second = failed.state.after(Woke, delay = 2.seconds)
        assertEquals(ScoreStep.Connect(2), second.steps.first())
        val open = second.state.after(on(2, SocketEvent.Opened(second.state.now.plus(1.seconds)))).state
        val current = open.after(on(2, SocketEvent.Arrived(Frame.Connected("sid"), open.now.plus(1.seconds)))).state
        val at = current.now

        val late = listOf(
            SocketEvent.Arrived(Frame.Heartbeat, at),
            SocketEvent.Arrived(checkpoint, at),
            SocketEvent.CheckpointRead(checkpoint, """{"events":[]}""", at),
            SocketEvent.CheckpointFailed(checkpoint, "SocketTimeoutException: timeout", at),
            SocketEvent.Ended("closed by the server: 1001 ", at),
        )

        for (event in late) {
            val turn = current.after(on(1, event))
            assertEquals("$event", CoreTurn(current.copy(now = turn.state.now)), turn)
        }
    }

    @Test
    fun `a socket that opens after its try was dropped is cancelled, and nothing else changes`() {
        val trying = firstTry().state
        // Scores switched off while it connects: nothing is wanted, and the try is let go.
        val off = trying.after(switches(scores = false))
        assertEquals(listOf(ScoreStep.Drop(1, "no topic wanted", retryAfter = null)), off.steps)

        val opened = off.state.after(on(1, SocketEvent.Opened(off.state.now)))

        assertEquals(CoreTurn(off.state.copy(now = opened.state.now), listOf(ScoreStep.Cancel(1))), opened)
    }

    @Test
    fun `a try waited for is let go when a new one starts`() {
        val failed = firstFailed()
        val retryAt = failed.state.now.plus(2.seconds)
        assertEquals(CoreStep.WakeAt(retryAt), failed.steps.last())

        // The network back before it: a try at once, and no wake for the one waited for.
        val back = failed.state.after(ScoreEvent.NetworkReturned)

        assertEquals(listOf(ScoreStep.Connect(2), CoreStep.WakeAt(null)), back.steps)
        // The moment it was due comes during the new try, which goes on.
        assertEquals(listOf(CoreStep.WakeAt(null)), reduce(back.state, Woke, retryAt).steps)
    }

    @Test
    fun `the silence watchdog is set again by every message of the open connection, and ends it once that long has passed with none`() {
        val trying = firstTry().state
        val openedAt = trying.now.plus(1.seconds)
        val opened = reduce(trying, on(1, SocketEvent.Opened(openedAt)), openedAt)
        assertEquals(CoreStep.WakeAt(openedAt + SILENCE), opened.steps.last())
        val connectedAt = openedAt.plus(5.seconds)
        val connected = reduce(opened.state, on(1, SocketEvent.Arrived(Frame.Connected("sid"), connectedAt)), connectedAt)
        assertEquals(CoreStep.WakeAt(connectedAt + SILENCE), connected.steps.last())
        val heardAt = connectedAt.plus(9.seconds)
        val heard = reduce(connected.state, on(1, SocketEvent.Arrived(Frame.Heartbeat, heardAt)), heardAt)
        assertEquals(listOf(CoreStep.WakeAt(heardAt + SILENCE)), heard.steps)

        // A wake when the watchdog was due before the last message ends nothing.
        assertEquals(listOf(CoreStep.WakeAt(heardAt + SILENCE)), reduce(heard.state, Woke, connectedAt + SILENCE).steps)
        val silent = reduce(heard.state, Woke, heardAt + SILENCE)

        // Open for longer than STEADY: the next try at once.
        assertEquals(listOf(ScoreStep.Drop(1, "no message for 30 s", retryAfter = Duration.ZERO), CoreStep.WakeAt(heardAt + SILENCE)), silent.steps)
    }

    /** [event] applied [delay] after this state's time. */
    private fun CoreState.after(event: CoreEvent, delay: Duration = 1.seconds): CoreTurn = reduce(this, event, now.plus(delay))

    private fun on(attempt: Int, event: SocketEvent) = ScoreEvent.OnAttempt(attempt, event)

    private fun switches(scores: Boolean) = SwitchesRead(Switches(scores = scores, tipOffReminders = false))

    /** Scores on, then the game played live: the turn that asks for the first try. */
    private fun firstTry(): CoreTurn = start.after(switches(scores = true)).state.after(PlayerChanged(played))

    /** The first try, its host not to be had: the turn that drops it, the next waited for. */
    private fun firstFailed(): CoreTurn = firstTry().state.let { trying -> trying.after(on(1, SocketEvent.Ended("host: UnknownHostException: Unable to resolve host", trying.now.plus(1.seconds)))) }
}
