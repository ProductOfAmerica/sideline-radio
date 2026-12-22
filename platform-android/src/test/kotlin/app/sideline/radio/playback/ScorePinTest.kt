package app.sideline.radio.playback

import app.sideline.radio.core.CoreState
import app.sideline.radio.core.ListenerChoices
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.Switches
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedEvent
import app.sideline.radio.data.scores.LastSeen
import app.sideline.radio.data.scores.OK_STATE
import app.sideline.radio.data.scores.Phase
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.okState
import app.sideline.radio.data.scores.okStateGame
import app.sideline.radio.data.scores.topicsOf
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.startTime
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

/** When the playing game's score is pinned, and what the pin says. */
class ScorePinTest {

    private val now = Instant.parse("2026-12-12T20:30:00Z")
    private val live = loaded(OK_STATE, isLive = true).copy(feedKey = checkNotNull(okState(now).feedKey))
    private val inPlay = okStateGame().copy(
        phase = Phase.In,
        shortDetail = "12:34 - 1st",
        teams = okStateGame().teams.map { team -> team.copy(score = if (team.location == "Oklahoma State") "7" else "3") },
    )
    private val pinned = PinnedScore(mediaId = OK_STATE, title = "Oklahoma State 7, Oklahoma 3", line = "12:34 - 1st", chip = "7-3")

    @Test
    fun `it says what the media card says, with the score as its chip`() {
        assertEquals(pinned, pinnedScore(state()))
    }

    @Test
    fun `it shows exactly while a pause control shows`() {
        for (status in NowPlaying.Status.entries) {
            assertEquals(status.name, pinned.takeIf { status.offersPause() }, pinnedScore(state(status)))
        }
    }

    @Test
    fun `none with scores off, for a replay, before the first score or once the game is over`() {
        assertNull(pinnedScore(state(scores = false)))
        assertNull(pinnedScore(state(item = live.copy(isLive = false))))
        assertNull(pinnedScore(state(shown = Board())))
        assertNull(pinnedScore(state(shown = board(okStateGame()))))
        assertNull(pinnedScore(state(shown = board(inPlay.copy(phase = Phase.Post)))))
    }

    @Test
    fun `a score only as of a past moment says when, and has no chip text`() {
        val stale = Board(mapOf(topicsOf("mbball").single() to TopicState.Stale(LastSeen(listOf(inPlay), at = now))))

        assertEquals(pinned.copy(line = "as of ${startTime(now, TimeZone.UTC)}", chip = null), pinnedScore(state(shown = stale).copy(zone = TimeZone.UTC)))
    }

    private fun board(game: FeedEvent) = Board(mapOf(topicsOf("mbball").single() to TopicState.Current(listOf(game))))

    private fun state(status: NowPlaying.Status = NowPlaying.Status.Playing, item: Playable = live, shown: Board = board(inPlay), scores: Boolean = true) = CoreState(
        now = now,
        choices = ListenerChoices(switches = Switches(scores = scores, tipOffReminders = false)),
        board = shown,
        playing = NowPlaying(item, status),
    )
}
