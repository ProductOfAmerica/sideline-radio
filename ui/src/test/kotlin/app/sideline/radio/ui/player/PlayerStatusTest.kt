package app.sideline.radio.ui.player

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.NowPlaying.Status
import app.sideline.radio.core.StreamTrouble
import app.sideline.radio.playback.loaded
import app.sideline.radio.rules.LiveEdge
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Pins what the player page, the mini player and drive mode say and offer in every playback state, as
 * PlayerStatus.kt decided it on 2026-12-06, so that a layout change cannot change it by accident.
 */
class PlayerStatusTest {

    private val table = listOf(
        Case(Status.Idle, null, null, Shown(null, false, MainAction.Play, null)),
        Case(Status.Loading, null, null, Shown("Connecting", false, MainAction.Pause, null)),
        // A replay or an episode playing has no status line.
        Case(Status.Playing, false, null, Shown(null, false, MainAction.Pause, null)),
        // Frame 9's On air (radio, whose edge is unknown), On air at the edge of a live window, and Behind live.
        Case(Status.Playing, true, LiveEdge.Unknown, Shown("On air", true, MainAction.Pause, null)),
        Case(Status.Playing, true, LiveEdge.AtEdge, Shown("On air", true, MainAction.Pause, null)),
        Case(Status.Playing, true, LiveEdge.Behind, Shown("Behind live", false, MainAction.Pause, null)),
        Case(Status.Pregame, null, null, Shown("Pregame", true, MainAction.Pause, null)),
        Case(Status.Postgame, null, LiveEdge.Unknown, Shown("Postgame", false, MainAction.Pause, null)),
        Case(Status.Postgame, null, LiveEdge.AtEdge, Shown("Postgame", false, MainAction.Pause, null)),
        Case(Status.Postgame, null, LiveEdge.Behind, Shown("Behind live", false, MainAction.Pause, null)),
        Case(Status.Paused, null, null, Shown("Paused", false, MainAction.Play, null)),
        Case(Status.Ended, true, null, Shown("Broadcast ended", false, MainAction.Retry, null)),
        Case(Status.Ended, false, null, Shown("Finished", false, MainAction.Play, null)),
        Case(Status.Failed, null, null, Shown("Playback stopped after an error", false, MainAction.Retry, null)),
        Case(Status.NotOnAir, null, null, Shown("Not on air yet", false, MainAction.Retry, "The station has not started this broadcast.")),
        Case(Status.NoLongerOnAir, null, null, Shown("No longer on air", false, MainAction.Retry, "This broadcast has ended.")),
    )

    @Test
    fun `every status, live or not, at every live edge shows what the table says`() {
        for ((status, live, edge) in everyStatusLiveAndEdge()) assertShowsWhatTheTableSays(status, live, edge)
    }

    @Test
    fun `the status says why it is connecting or has stopped, and a screen reader is told of those without the score`() {
        val table = mapOf(
            // An ordinary connect or rebuffer: nothing new on screen, nothing announced.
            (Status.Loading to null) to ("Connecting" to null),
            (Status.Loading to StreamTrouble.Dropped) to ("Reconnecting" to "Reconnecting"),
            (Status.Loading to StreamTrouble.NoInternet) to ("No internet, still trying" to "No internet, still trying"),
            (Status.Failed to null) to ("Playback stopped after an error" to "Playback stopped after an error"),
            (Status.Failed to StreamTrouble.NoInternet) to ("Stopped: no internet" to "Stopped: no internet"),
            (Status.Failed to StreamTrouble.StationUnreachable) to ("Stopped: can't reach the station" to "Stopped: can't reach the station"),
            (Status.NotOnAir to null) to ("Not on air yet" to "Not on air yet"),
            (Status.NoLongerOnAir to null) to ("No longer on air" to "No longer on air"),
            (Status.Ended to null) to ("Finished" to "Finished"),
            (Status.Paused to null) to ("Paused" to null),
            (Status.Playing to null) to (null to null),
        )
        val said = table.keys.associateWith { (status, trouble) ->
            val player = NowPlaying(loaded("ep"), status = status, trouble = trouble)
            player.statusLine() to player.announcement()
        }
        assertEquals(table, said)
    }

    @Test
    fun `a button that says Listen or Play acts unless what is loaded already plays or tries to`() {
        val stopped = Status.entries.filter { status -> NowPlaying(loaded("ep"), status = status).isStopped() }
        assertEquals(listOf(Status.Idle, Status.Paused, Status.Ended, Status.Failed, Status.NotOnAir, Status.NoLongerOnAir), stopped)
    }

    @Test
    fun `only a broadcast behind its live edge is behind live`() {
        assertEquals(
            mapOf(LiveEdge.Unknown to false, LiveEdge.AtEdge to false, LiveEdge.Behind to true),
            LiveEdge.entries.associateWith { NowPlaying(liveEdge = it).isBehindLive() },
        )
    }

    @Test
    fun `the transport follows whether the stream can be seeked and whether it is live, whatever its status`() {
        val table = mapOf(
            // A radio stream, or a live window not measured yet.
            (true to null) to Transport.Unseekable,
            (true to 4_800_000.milliseconds) to Transport.LiveWindow(4_800_000.milliseconds),
            // A replay or an episode before and after its length is known.
            (false to null) to Transport.Unseekable,
            (false to 7_270_000.milliseconds) to Transport.OnDemand(7_270_000.milliseconds),
        )
        for (status in Status.entries) {
            for (edge in LiveEdge.entries) assertTransports(table, status, edge)
        }
    }

    @Test
    fun `the main button's words and what it says to accessibility services`() {
        assertEquals(listOf("Play", "Pause", "Try again"), MainAction.entries.map(MainAction::label))
    }

    @Test
    fun `canSeekBack and canSeekForward match the 5-slot transport rules across on-demand, live edge, behind live, unseekable, and retry`() {
        // On-demand with known duration: both back and forward active when not in Retry.
        val episode = NowPlaying(loaded("ep"), status = Status.Playing, duration = 1_800_000.milliseconds)
        assertEquals(true to true, episode.canSeekBack() to episode.canSeekForward())

        // On-demand before duration is parsed (Unseekable): both disabled.
        val bufferingEpisode = episode.copy(duration = null, status = Status.Loading)
        assertEquals(false to false, bufferingEpisode.canSeekBack() to bufferingEpisode.canSeekForward())

        // Live HLS window at live edge: back active, forward disabled.
        val liveAtEdge = NowPlaying(loaded("live", isLive = true), status = Status.Playing, duration = 3_600_000.milliseconds, liveEdge = LiveEdge.AtEdge)
        assertEquals(true to false, liveAtEdge.canSeekBack() to liveAtEdge.canSeekForward())

        // Live HLS window behind live (4A): both back and forward active.
        val liveBehind = liveAtEdge.copy(liveEdge = LiveEdge.Behind)
        assertEquals(true to true, liveBehind.canSeekBack() to liveBehind.canSeekForward())

        // Unseekable live radio stream: both disabled.
        val radio = NowPlaying(loaded("radio", isLive = true), status = Status.Playing)
        assertEquals(false to false, radio.canSeekBack() to radio.canSeekForward())

        // Retry states (Failed, NotOnAir, NoLongerOnAir, live Ended): both disabled even if the duration is still set.
        for (retryStatus in listOf(Status.Failed, Status.NotOnAir, Status.NoLongerOnAir, Status.Ended)) {
            val failedLive = liveBehind.copy(status = retryStatus)
            assertEquals(false to false, failedLive.canSeekBack() to failedLive.canSeekForward())
        }
    }

    private fun assertShowsWhatTheTableSays(status: Status, live: Boolean, edge: LiveEdge) {
        val cases = table.filter { it.status == status && (it.live ?: live) == live && (it.edge ?: edge) == edge }
        assertEquals("one row of the table for $status, live $live, $edge", 1, cases.size)
        val player = NowPlaying(loaded("item", isLive = live), status = status, liveEdge = edge)
        val shown = Shown(player.statusLine(), player.isOnAir(), player.mainAction(), player.explanation())
        assertEquals("$status, live $live, $edge", cases.single().shown, shown)
    }

    private fun assertTransports(table: Map<Pair<Boolean, Duration?>, Transport>, status: Status, edge: LiveEdge) {
        for ((key, transport) in table) {
            val (live, duration) = key
            val player = NowPlaying(loaded("item", isLive = live), status = status, duration = duration, liveEdge = edge)
            assertEquals("$status, live $live, length $duration, $edge", transport, player.transport())
        }
    }

    private fun everyStatusLiveAndEdge(): List<Triple<Status, Boolean, LiveEdge>> = Status.entries.flatMap { status -> listOf(false, true).flatMap { live -> LiveEdge.entries.map { edge -> Triple(status, live, edge) } } }

    /** The status line, whether it takes the on-air green, the main button, and the line of explanation. */
    private data class Shown(val line: String?, val green: Boolean, val action: MainAction, val explanation: String?)

    /** [live] and [edge] are null where every value shows the same. */
    private data class Case(val status: Status, val live: Boolean?, val edge: LiveEdge?, val shown: Shown)
}
