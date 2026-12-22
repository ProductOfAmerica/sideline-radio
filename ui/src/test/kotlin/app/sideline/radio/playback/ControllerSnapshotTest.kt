package app.sideline.radio.playback

import androidx.media3.common.Player
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.NowPlaying.Status
import app.sideline.radio.ui.player.MainAction
import app.sideline.radio.ui.player.mainAction
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Verifies that [ControllerSnapshot.status] and [ControllerSnapshot.toggleStep] never disagree with
 * [mainAction], including during reconnect waits and phone-call audio suppression.
 */
class ControllerSnapshotTest {

    @Test
    fun `waiting to reconnect after an error or a closed radio stream shows Connecting and pauses when tapped`() {
        val reconnectingAfterError = ControllerSnapshot(
            hasItem = true,
            hasError = true,
            playWhenReady = true,
        )
        assertEquals(Status.Loading, reconnectingAfterError.status())
        assertEquals(ToggleStep.Pause, reconnectingAfterError.tapAsShown())

        val reconnectingClosedRadio = ControllerSnapshot(
            hasItem = true,
            playWhenReady = true,
            playbackState = Player.STATE_ENDED,
            isRadioStream = true,
        )
        assertEquals(Status.Loading, reconnectingClosedRadio.status())
        assertEquals(ToggleStep.Pause, reconnectingClosedRadio.tapAsShown())
    }

    @Test
    fun `giving up leaves Failed, or NotOnAir, when paused on an error`() {
        val failed = ControllerSnapshot(hasItem = true, hasError = true)
        assertEquals(Status.Failed, failed.status())

        // The core tells no longer on air from not on air yet, by the broadcast's phase (PlayingStatusTest).
        val notOnAir = failed.copy(notOnAirError = true)
        assertEquals(Status.NotOnAir, notOnAir.status())
    }

    @Test
    fun `a listener's pause while the stream is being retried reads Paused, not an error or an end`() {
        val onError = ControllerSnapshot(hasItem = true, hasError = true, pausedByListener = true)
        assertEquals(Status.Paused, onError.status())
        assertEquals(Status.Paused, onError.copy(notOnAirError = true).status())
        assertEquals(ToggleStep.Restart(seekToDefault = false), onError.tapAsShown())

        val closedRadio = ControllerSnapshot(hasItem = true, playbackState = Player.STATE_ENDED, isRadioStream = true, pausedByListener = true)
        assertEquals(Status.Paused, closedRadio.status())
        assertEquals(ToggleStep.Play(prepare = false, seekToDefault = true), closedRadio.tapAsShown())
    }

    @Test
    fun `playback held back by a phone call reads Paused and resumes without preparing again`() {
        for (state in listOf(Player.STATE_READY, Player.STATE_BUFFERING)) {
            val heldBack = ControllerSnapshot(
                hasItem = true,
                playWhenReady = true,
                playbackState = state,
                suppressed = true,
            )
            assertEquals(Status.Paused, heldBack.status())
            assertEquals(ToggleStep.Play(prepare = false, seekToDefault = false), heldBack.tapAsShown())
        }
    }

    @Test
    fun `a closed radio stream waiting to reconnect through a phone call reads Paused, not Broadcast ended`() {
        val heldBack = ControllerSnapshot(
            hasItem = true,
            playWhenReady = true,
            playbackState = Player.STATE_ENDED,
            isRadioStream = true,
            suppressed = true,
        )
        assertEquals(Status.Paused, heldBack.status())
        assertEquals(ToggleStep.Play(prepare = false, seekToDefault = true), heldBack.tapAsShown())

        // Paused by the service giving up, or a stream that is no radio station's: it has ended.
        assertEquals(Status.Ended, heldBack.copy(playWhenReady = false).status())
        assertEquals(Status.Ended, heldBack.copy(isRadioStream = false).status())
    }

    @Test
    fun `a tap pauses if and only if its button offered Pause, across every combination of controller inputs`() {
        for (snapshot in everySnapshot()) assertTapMatchesButton(snapshot)
    }

    @Test
    fun `a tap follows the button it was made on, though the player changed while the app was away`() {
        // On its return the app keeps its last state until it connects to the player, so the button still reads Pause.
        val pausedMeanwhile = ControllerSnapshot(hasItem = true, playbackState = Player.STATE_READY)
        assertEquals(Status.Paused, pausedMeanwhile.status())
        assertEquals(ToggleStep.Pause, pausedMeanwhile.toggleStep(shown = Status.Playing))

        // Given up on an error meanwhile: a tap on Pause does not start the stream again, and one on
        // Play starts it afresh, as Try again does.
        val failedMeanwhile = ControllerSnapshot(hasItem = true, hasError = true)
        assertEquals(Status.Failed, failedMeanwhile.status())
        assertEquals(ToggleStep.Pause, failedMeanwhile.toggleStep(shown = Status.Playing))
        assertEquals(ToggleStep.Restart(seekToDefault = false), failedMeanwhile.toggleStep(shown = Status.Paused))

        // Resumed meanwhile from a headset: a tap on Play resumes, which is already done.
        val resumedMeanwhile = ControllerSnapshot(
            hasItem = true,
            playWhenReady = true,
            playbackState = Player.STATE_READY,
            isPlaying = true,
        )
        assertEquals(Status.Playing, resumedMeanwhile.status())
        assertEquals(
            ToggleStep.Play(prepare = false, seekToDefault = false),
            resumedMeanwhile.toggleStep(shown = Status.Paused),
        )

        // Waiting to reconnect after an error meanwhile: a tap on Play starts afresh, as Try again does,
        // which joins a live broadcast at its live edge.
        val failingMeanwhile = ControllerSnapshot(hasItem = true, hasError = true, playWhenReady = true)
        assertEquals(Status.Loading, failingMeanwhile.status())
        assertEquals(ToggleStep.Restart(seekToDefault = false), failingMeanwhile.toggleStep(shown = Status.Paused))
        assertEquals(
            ToggleStep.Restart(seekToDefault = true),
            failingMeanwhile.copy(isLiveBroadcast = true).toggleStep(shown = Status.Paused),
        )

        // A radio stream that closed meanwhile, waiting to reconnect: a tap on Play opens it again.
        val closedMeanwhile = ControllerSnapshot(
            hasItem = true,
            playWhenReady = true,
            playbackState = Player.STATE_ENDED,
            isRadioStream = true,
        )
        assertEquals(Status.Loading, closedMeanwhile.status())
        assertEquals(
            ToggleStep.Play(prepare = false, seekToDefault = true),
            closedMeanwhile.toggleStep(shown = Status.Paused),
        )
    }

    @Test
    fun `an error met during a phone call reads Paused, and its Play starts afresh as Try again does`() {
        val failedDuringCall = ControllerSnapshot(hasItem = true, hasError = true, playWhenReady = true, suppressed = true)
        assertEquals(Status.Paused, failedDuringCall.status())
        assertEquals(ToggleStep.Restart(seekToDefault = false), failedDuringCall.tapAsShown())
    }

    @Test
    fun `starting from idle prepares and starting from ended seeks to default position`() {
        val idle = ControllerSnapshot(hasItem = true)
        assertEquals(ToggleStep.Play(prepare = true, seekToDefault = false), idle.tapAsShown())

        val ended = ControllerSnapshot(hasItem = true, playbackState = Player.STATE_ENDED)
        assertEquals(ToggleStep.Play(prepare = false, seekToDefault = true), ended.tapAsShown())

        val empty = ControllerSnapshot(hasItem = false)
        assertEquals(ToggleStep.Play(prepare = false, seekToDefault = false), empty.tapAsShown())
    }

    /** The step for a tap on the button as this snapshot draws it. */
    private fun ControllerSnapshot.tapAsShown(): ToggleStep = toggleStep(status())

    /**
     * Each value of each input against every value of the others, playing whenever a player would be, and
     * live whenever the item is a radio stream, whatever the live input.
     */
    private fun everySnapshot(): List<ControllerSnapshot> {
        val booleans = listOf(false, true)
        val states = listOf(Player.STATE_IDLE, Player.STATE_BUFFERING, Player.STATE_READY, Player.STATE_ENDED)
        val inputs = listOf<(ControllerSnapshot) -> List<ControllerSnapshot>>(
            { snapshot -> booleans.map { value -> snapshot.copy(hasItem = value) } },
            { snapshot -> booleans.map { value -> snapshot.copy(hasError = value) } },
            { snapshot -> booleans.map { value -> snapshot.copy(notOnAirError = value) } },
            { snapshot -> booleans.map { value -> snapshot.copy(playWhenReady = value) } },
            { snapshot -> states.map { value -> snapshot.copy(playbackState = value) } },
            { snapshot -> booleans.map { value -> snapshot.copy(suppressed = value) } },
            { snapshot -> booleans.map { value -> snapshot.copy(isRadioStream = value) } },
            { snapshot -> booleans.map { value -> snapshot.copy(isLiveBroadcast = value) } },
            { snapshot -> booleans.map { value -> snapshot.copy(pausedByListener = value && !snapshot.playWhenReady) } },
        )
        return inputs.fold(listOf(ControllerSnapshot(hasItem = false))) { snapshots, input -> snapshots.flatMap(input) }
            .map {
                it.copy(
                    isPlaying = it.hasItem && !it.hasError && it.playbackState == Player.STATE_READY && it.playWhenReady && !it.suppressed,
                    isLiveBroadcast = it.isRadioStream || it.isLiveBroadcast,
                )
            }
    }

    private fun assertTapMatchesButton(snapshot: ControllerSnapshot) {
        val status = snapshot.status()
        val action = NowPlaying(
            item = loaded("id", isLive = snapshot.isLiveBroadcast).takeIf { snapshot.hasItem },
            status = status,
        ).mainAction()
        val step = snapshot.tapAsShown()
        assertEquals("Mismatch for $snapshot ($status -> $action vs $step)", action == MainAction.Pause, step == ToggleStep.Pause)
        // A button drawn from an older status: togglePlayPause counts an audio
        // start where that status does not offer Pause, and must not pause then.
        // Its Play over an error, given up on or not, is Try again's fresh start.
        for (shown in Status.entries) {
            val tapped = snapshot.toggleStep(shown)
            assertEquals("Tap on $shown for $snapshot", shown.offersPause(), tapped == ToggleStep.Pause)
            assertEquals("Tap on $shown for $snapshot", snapshot.hasError && !shown.offersPause(), tapped == snapshot.restartStep())
        }
    }
}
