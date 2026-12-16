package app.sideline.radio.playback

import androidx.media3.common.PlaybackException
import app.sideline.radio.playback.ReconnectTracker.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/**
 * Verifies [LoaderGrants] handover and reset rules and [ReconnectPhase] transitions and side-effects.
 */
class ReconnectorTest {

    private val radioUri = "https://stream.example.com/live.mp3"
    private val segmentUri = "https://cdn.example.com/seg-42.aac"
    private val origin = TestTimeSource().markNow()

    @Test
    fun `a radio stream that skips its loader wait hands the next wait to Reconnector, unless the listener acted`() {
        val grants = LoaderGrants()

        // Granted a 15 s loader wait at t = 1_000.
        assertEquals(15.seconds, grants.onRetryGranted(radioUri, isRadioRoot = true, now = at(1_000), delay = 15.seconds))
        assertNull(grants.takeHandOver(radioUri))

        // ProgressiveMediaPeriod retried early after 500 ms: cut short -> hand over to Reconnector.
        assertNull(grants.onRetryGranted(radioUri, isRadioRoot = true, now = at(1_500), delay = 15.seconds))
        assertEquals(HandOver(radioUri, 15.seconds), grants.takeHandOver(radioUri))
        assertNull(grants.takeHandOver(radioUri))

        // Listener pauses/resumes or taps Retry after another 15 s grant: reset clears the remembered grant,
        // so the fresh attempt retries in place instead of being falsely treated as cut short.
        assertEquals(15.seconds, grants.onRetryGranted(radioUri, isRadioRoot = true, now = at(2_000), delay = 15.seconds))
        grants.reset()
        assertEquals(Duration.ZERO, grants.onRetryGranted(radioUri, isRadioRoot = true, now = at(2_200), delay = Duration.ZERO))
        assertNull(grants.takeHandOver(radioUri))
    }

    @Test
    fun `HLS segment loaders running concurrently never trigger radio cut-short handover`() {
        val grants = LoaderGrants()
        assertEquals(4.seconds, grants.onRetryGranted(segmentUri, isRadioRoot = false, now = at(1_000), delay = 4.seconds))
        assertEquals(4.seconds, grants.onRetryGranted(segmentUri, isRadioRoot = false, now = at(1_100), delay = 4.seconds))
        assertNull(grants.takeHandOver(segmentUri))
    }

    @Test
    fun `a live stream restart keeps the outage open across its own setMediaItem transition and holds the wake margin`() {
        val failed = ReconnectPhase.Watching.after(
            ReconnectEvent.PlayerFailed(isLive = true, playlistStuck = false, decision = Decision.Retry(4.seconds)),
        )
        assertEquals(ReconnectTurn(ReconnectPhase.Waiting(rejoinLive = true), ReconnectStep.ScheduleRestart(4.seconds)), failed)

        // Timer fires for a radio stream: enters Restarting and asks for a fresh item.
        val restarting = failed.phase.after(ReconnectEvent.RestartDue(canRestart = true, isRadio = true))
        assertEquals(ReconnectTurn(ReconnectPhase.Restarting, ReconnectStep.BeginRestart(Rejoin.FreshRadioItem)), restarting)

        // setMediaItem synchronously triggers onMediaItemTransition: must NOT reset the outage board.
        val duringSetItem = restarting.phase.after(ReconnectEvent.MediaItemTransitioned)
        assertEquals(ReconnectTurn(ReconnectPhase.Restarting, ReconnectStep.None), duringSetItem)

        // Once prepare() is called, returns to Watching while holding the bridge wake margin.
        val dispatched = duringSetItem.phase.after(ReconnectEvent.RestartDispatched)
        assertEquals(ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.HoldWakeMargin), dispatched)
    }

    @Test
    fun `HLS live window seeks to live edge unless the playlist is stuck, and on-demand resumes in place`() {
        val liveHls = ReconnectPhase.Watching
            .after(ReconnectEvent.PlayerFailed(isLive = true, playlistStuck = false, decision = Decision.Retry(2.seconds))).phase
            .after(ReconnectEvent.RestartDue(canRestart = true, isRadio = false))
        assertEquals(ReconnectStep.BeginRestart(Rejoin.LiveEdge), liveHls.step)

        val stuckHls = ReconnectPhase.Watching
            .after(ReconnectEvent.PlayerFailed(isLive = true, playlistStuck = true, decision = Decision.Retry(2.seconds))).phase
            .after(ReconnectEvent.RestartDue(canRestart = true, isRadio = false))
        assertEquals(ReconnectStep.BeginRestart(Rejoin.InPlace), stuckHls.step)

        val onDemand = ReconnectPhase.Watching
            .after(ReconnectEvent.PlayerFailed(isLive = false, playlistStuck = false, decision = Decision.Retry(2.seconds))).phase
            .after(ReconnectEvent.RestartDue(canRestart = true, isRadio = false))
        assertEquals(ReconnectStep.BeginRestart(Rejoin.InPlace), onDemand.step)
    }

    @Test
    fun `listener action or external item transition cancels a pending wait and resets the board, while release does not`() {
        val waiting = ReconnectPhase.Waiting(rejoinLive = true)
        assertEquals(
            ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.StandDown(resetBoard = true)),
            waiting.after(ReconnectEvent.ListenerActed),
        )
        assertEquals(
            ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.StandDown(resetBoard = true)),
            waiting.after(ReconnectEvent.MediaItemTransitioned),
        )
        assertEquals(
            ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.StandDown(resetBoard = false)),
            waiting.after(ReconnectEvent.Released),
        )
    }

    @Test
    fun `unhealable errors, GiveUp, NotOnAir, and ended radio streams pause cleanly with the right verdict`() {
        assertTrue(mayHealOnRestart(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, isLive = true))
        assertFalse(mayHealOnRestart(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, isLive = false))
        assertTrue(mayHealOnRestart(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, isLive = false))
        assertFalse(mayHealOnRestart(PlaybackException.ERROR_CODE_DECODING_FAILED, isLive = true))

        assertEquals(
            ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.GiveUp(notOnAir = false)),
            ReconnectPhase.Watching.after(ReconnectEvent.PlayerFailed(isLive = false, playlistStuck = false, decision = Decision.GiveUp)),
        )
        assertEquals(
            ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.GiveUp(notOnAir = true)),
            ReconnectPhase.Waiting(rejoinLive = true).after(ReconnectEvent.PlayerFailed(isLive = true, playlistStuck = false, decision = Decision.NotOnAir)),
        )
        assertEquals(
            ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.GiveUp(notOnAir = false)),
            ReconnectPhase.Watching.after(ReconnectEvent.RadioEnded(Decision.NotOnAir)),
        )
    }

    @Test
    fun `RestartDispatched outside Restarting is an invalid transition`() {
        assertThrows(IllegalStateException::class.java) {
            ReconnectPhase.Watching.after(ReconnectEvent.RestartDispatched)
        }
        assertThrows(IllegalStateException::class.java) {
            ReconnectPhase.Waiting(rejoinLive = true).after(ReconnectEvent.RestartDispatched)
        }
    }

    @Test
    fun `a restart due that cannot run stands down, one outside a wait changes nothing, and an ended radio stream waits to retry`() {
        assertEquals(
            ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.StandDown(resetBoard = false)),
            ReconnectPhase.Waiting(rejoinLive = true).after(ReconnectEvent.RestartDue(canRestart = false, isRadio = true)),
        )
        for (phase in listOf(ReconnectPhase.Watching, ReconnectPhase.Restarting)) {
            assertEquals(ReconnectTurn(phase, ReconnectStep.None), phase.after(ReconnectEvent.RestartDue(canRestart = true, isRadio = true)))
        }
        assertEquals(
            ReconnectTurn(ReconnectPhase.Waiting(rejoinLive = true), ReconnectStep.ScheduleRestart(3.seconds)),
            ReconnectPhase.Watching.after(ReconnectEvent.RadioEnded(Decision.Retry(3.seconds))),
        )
        assertEquals(
            ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.GiveUp(notOnAir = false)),
            ReconnectPhase.Watching.after(ReconnectEvent.RadioEnded(Decision.GiveUp)),
        )
        assertEquals(
            ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.GiveUp(notOnAir = false)),
            ReconnectPhase.Watching.after(ReconnectEvent.PlayerFailed(isLive = true, playlistStuck = false, decision = Decision.GiveUp)),
        )
        assertEquals(
            ReconnectTurn(ReconnectPhase.Watching, ReconnectStep.StandDown(resetBoard = true)),
            ReconnectPhase.Watching.after(ReconnectEvent.MediaItemTransitioned),
        )
    }

    private fun at(milliseconds: Long) = origin + milliseconds.milliseconds
}
