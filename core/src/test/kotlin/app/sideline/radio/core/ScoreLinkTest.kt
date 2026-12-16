package app.sideline.radio.core

import app.sideline.radio.data.scores.Frame
import app.sideline.radio.data.scores.SocketEvent
import app.sideline.radio.data.scores.ZlibInflater
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ScoreLinkTest {

    private val reading = Instant.parse("2026-12-14T18:00:00Z")
    private val transport = FakeTransport()
    private val posted = mutableListOf<CoreEvent>()
    private val checkpoint = Frame.Checkpoint(topic = "event-401", mid = 7, url = "https://scores.example/checkpoints/401")

    @Test
    fun `a connect opens a socket on the transport, and what happens on it is posted as the try's events`() = runTest {
        val link = link()
        link.perform(ScoreStep.Connect(attempt = 1))
        runCurrent()
        val listener = checkNotNull(transport.listener) { "the transport was asked to connect" }
        listener.opened(FakeSocket())
        listener.message("""{"op":"B"}""")
        listener.ended("closed by the server")
        assertEquals(
            listOf(
                onAttempt(1, SocketEvent.Opened(reading)),
                onAttempt(1, SocketEvent.Arrived(Frame.Heartbeat, reading)),
                onAttempt(1, SocketEvent.Ended("closed by the server", reading)),
            ),
            posted,
        )
    }

    @Test
    fun `a connect that fails ends the try with the failure's message, or its kind when it has none`() = runTest {
        val link = link()
        transport.connectFailure = IOException("no host")
        link.perform(ScoreStep.Connect(attempt = 1))
        runCurrent()
        transport.connectFailure = IOException()
        link.perform(ScoreStep.Connect(attempt = 2))
        runCurrent()
        assertEquals(listOf(onAttempt(1, SocketEvent.Ended("no host", reading)), onAttempt(2, SocketEvent.Ended("IOException", reading))), posted)
    }

    @Test
    fun `a send goes out on the socket the try opened, and with none open is a mistake`() = runTest {
        val link = link()
        val socket = FakeSocket()
        link.perform(ScoreStep.Connect(attempt = 1))
        runCurrent()
        checkNotNull(transport.listener).opened(socket)
        link.perform(ScoreStep.Send(attempt = 1, text = """{"op":"S","tc":"event-401"}"""))
        assertEquals(listOf("""{"op":"S","tc":"event-401"}"""), socket.sent)
        assertThrows(IllegalStateException::class.java) { link.perform(ScoreStep.Send(attempt = 2, text = "x")) }
    }

    @Test
    fun `a fetch posts the checkpoint read, or its failure's message`() = runTest {
        val link = link()
        link.perform(ScoreStep.Connect(attempt = 1))
        link.perform(ScoreStep.Fetch(attempt = 1, checkpoint = checkpoint))
        runCurrent()
        transport.checkpointFailure = IOException("404")
        link.perform(ScoreStep.Fetch(attempt = 1, checkpoint = checkpoint))
        runCurrent()
        assertEquals(
            listOf(
                onAttempt(1, SocketEvent.CheckpointRead(checkpoint, "snapshot of ${checkpoint.url}", reading)),
                onAttempt(1, SocketEvent.CheckpointFailed(checkpoint, "404", reading)),
            ),
            posted,
        )
    }

    @Test
    fun `a drop with no retry closes the socket as the protocol asks, and ends all the try started`() = runTest {
        val link = link()
        val socket = FakeSocket()
        link.perform(ScoreStep.Connect(attempt = 1))
        runCurrent()
        checkNotNull(transport.listener).opened(socket)
        link.perform(ScoreStep.Drop(attempt = 1, reason = "no longer wanted", retryAfter = null))
        runCurrent()
        assertTrue(socket.closed)
        assertFalse(socket.cancelled)
        assertTrue("what the try started is cancelled", transport.connectCancelled)
    }

    @Test
    fun `a drop with a retry lets the socket go at once, and ends all the try started`() = runTest {
        val link = link()
        val socket = FakeSocket()
        link.perform(ScoreStep.Connect(attempt = 1))
        runCurrent()
        checkNotNull(transport.listener).opened(socket)
        link.perform(ScoreStep.Drop(attempt = 1, reason = "the socket failed", retryAfter = 5.seconds))
        runCurrent()
        assertTrue(socket.cancelled)
        assertFalse(socket.closed)
        assertTrue("what the try started is cancelled", transport.connectCancelled)
    }

    @Test
    fun `a drop of no try, and a cancel of a try with no socket, leave the running try alone`() = runTest {
        val link = link()
        val socket = FakeSocket()
        link.perform(ScoreStep.Connect(attempt = 1))
        runCurrent()
        checkNotNull(transport.listener).opened(socket)
        link.perform(ScoreStep.Drop(attempt = null, reason = "nothing under way", retryAfter = null))
        link.perform(ScoreStep.Cancel(attempt = 2))
        runCurrent()
        assertFalse(socket.closed || socket.cancelled || transport.connectCancelled)
    }

    private fun TestScope.link() = ScoreLink(transport, ZlibInflater { error("no compressed payload in this test") }, backgroundScope, { reading }, posted::add)

    private fun onAttempt(attempt: Int, event: SocketEvent) = ScoreEvent.OnAttempt(attempt, event)

    private class FakeSocket : TransportSocket {
        val sent = mutableListOf<String>()
        var closed = false
        var cancelled = false

        override fun send(text: String) {
            sent += text
        }

        override fun close() {
            closed = true
        }

        override fun cancel() {
            cancelled = true
        }
    }

    private class FakeTransport : ScoreTransport {
        var listener: TransportListener? = null
        var connectFailure: IOException? = null
        var checkpointFailure: IOException? = null
        var connectCancelled = false

        override suspend fun connect(listener: TransportListener) {
            connectFailure?.let { throw it }
            this.listener = listener
            try {
                awaitCancellation()
            } finally {
                connectCancelled = true
            }
        }

        override suspend fun checkpoint(url: String): String {
            checkpointFailure?.let { throw it }
            return "snapshot of $url"
        }
    }
}
