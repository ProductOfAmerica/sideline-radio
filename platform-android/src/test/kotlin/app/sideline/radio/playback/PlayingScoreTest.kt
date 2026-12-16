package app.sideline.radio.playback

import app.sideline.radio.core.CoreState
import app.sideline.radio.core.ListenerChoices
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.Switches
import app.sideline.radio.core.nowPlaying
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.GameScore
import app.sideline.radio.data.scores.OK_STATE
import app.sideline.radio.data.scores.Phase
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.okState
import app.sideline.radio.data.scores.okStateGame
import app.sideline.radio.data.scores.topicsOf
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.detail
import app.sideline.radio.rules.playingScore
import app.sideline.radio.rules.startTime
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** What the session shows of the playing game, and when a change of it goes out. */
class PlayingScoreTest {

    private val key = FeedKey(sport = "mbball", start = Instant.parse("2026-12-12T19:30:00Z"), home = "Oklahoma State", away = "Oklahoma")
    private val live = key.playingScore(GameScore(home = "30", away = "28", ScoreState.Current("12:34 - 1st")))
    private val shownAt = Instant.parse("2026-12-12T20:00:00Z")
    private val newYork = TimeZone.of("America/New_York")

    @Test
    fun `the session reads as the rows do, its names the row's way round, the clock or what stands for it under them`() {
        assertEquals("Oklahoma State 30, Oklahoma 28", live.title)
        assertEquals("12:34 - 1st", live.detail(newYork))
        assertEquals("12:34 - 1st", live.copy(state = ScoreState.Held("12:34 - 1st")).detail(newYork))
        assertEquals("as of ${startTime(shownAt, newYork)}", live.copy(state = ScoreState.AsOf(shownAt)).detail(newYork))
        assertEquals("Final", live.copy(state = ScoreState.Final).detail(newYork))
    }

    @Test
    fun `a score, a hold, its release and the end go out at once, a clock alone a second after the last`() {
        val now = shownAt.plus(300.milliseconds)
        val held = live.copy(state = ScoreState.Held("12:34 - 1st"))
        for (next in listOf(key.playingScore(GameScore(home = "32", away = "28", ScoreState.Current("12:10 - 1st"))), held, live.copy(state = ScoreState.Final), null)) {
            assertEquals(next.toString(), now, sessionUpdateAt(live, shownAt, next, now))
        }
        assertEquals(now, sessionUpdateAt(held, shownAt, live, now))
        assertEquals(now, sessionUpdateAt(null, shownAt, live, now))

        val clock = live.copy(state = ScoreState.Current("12:20 - 1st"))
        assertEquals(shownAt.plus(CLOCK_GAP), sessionUpdateAt(live, shownAt, clock, now))
        assertEquals(shownAt.plus(5.seconds), sessionUpdateAt(live, shownAt, clock, shownAt.plus(5.seconds)))
    }

    @Test
    fun `the score is the core selector's, the game played live as its row on air has it, none with scores off or for a replay`() {
        val now = Instant.parse("2026-12-12T20:30:00Z")
        val game = checkNotNull(okState(now).feedKey)
        val live = loaded(OK_STATE, isLive = true).copy(feedKey = game)
        val inPlay = okStateGame().copy(phase = Phase.In, shortDetail = "12:34 - 1st", teams = okStateGame().teams.map { team -> team.copy(score = if (team.location == "Oklahoma State") "30" else "28") })
        val board = Board(mapOf(topicsOf("mbball").single() to TopicState.Current(listOf(inPlay))))
        fun scoreOf(item: Playable, shown: Board = board, scores: Boolean? = true) = nowPlaying(
            CoreState(now = now, choices = ListenerChoices(switches = scores?.let { on -> Switches(scores = on, tipOffReminders = false) }), board = shown, playing = NowPlaying(item, NowPlaying.Status.Playing)),
        ).score

        assertEquals(game.playingScore(GameScore(home = "30", away = "28", ScoreState.Current("12:34 - 1st"))), scoreOf(live))
        assertNull("scores off", scoreOf(live, scores = false))
        assertNull("the switch not read yet", scoreOf(live, scores = null))
        assertNull("a replay of the game", scoreOf(live.copy(isLive = false)))
        assertNull("before its game starts", scoreOf(live, shown = Board(mapOf(topicsOf("mbball").single() to TopicState.Current(listOf(okStateGame()))))))
        assertNull("nothing of it on the board", scoreOf(live, shown = Board()))
    }
}
