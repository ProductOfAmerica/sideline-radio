package app.sideline.radio.core

import app.sideline.radio.core.CoreEvent.SleepTimerChanged
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedEvent
import app.sideline.radio.data.scores.FeedTeam
import app.sideline.radio.data.scores.HeldGame
import app.sideline.radio.data.scores.LastSeen
import app.sideline.radio.data.scores.Phase
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.feedKey
import app.sideline.radio.data.scores.topicsOf
import app.sideline.radio.rules.Playable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class SleepTimerTest {

    private val now = Instant.parse("2026-12-12T20:00:00Z")
    private val start = Instant.parse("2026-12-12T19:30:00Z")
    private val key = checkNotNull(feedKey(sport = "mbball", start = start, home = "Oklahoma State", away = "Oklahoma"))
    private val live = loaded("okstate").copy(feedKey = key)

    @Test
    fun `the core keeps the sleep timer as the service last reported it`() {
        val timer = SleepTimer(SleepChoice.After(5.minutes), now + 5.minutes)

        val set = reduce(CoreState(now = now), SleepTimerChanged(timer), now).state
        assertEquals(timer, set.sleepTimer)

        assertNull(reduce(set, SleepTimerChanged(timer = null), now).state.sleepTimer)
    }

    @Test
    fun `the end of a game can be waited for while the feed has the loaded live item's game, not over`() {
        assertEquals(key, playing(live, board(Phase.In)).endingGame())
        assertEquals(key, playing(live, board(Phase.Pre)).endingGame())
        // Held as of the last moment the feed was current.
        val stale = Board(mapOf(topicsOf("mbball").single() to TopicState.Stale(LastSeen(listOf(game(Phase.In)), now))))
        assertEquals(key, playing(live, stale).endingGame())
    }

    @Test
    fun `it cannot for a game over or not on the board, an item on demand, or with Scores off`() {
        assertNull("over", playing(live, board(Phase.Post)).endingGame())
        assertNull("not on the board", playing(live, Board()).endingGame())
        assertNull("on demand", playing(live.copy(isLive = false), board(Phase.In)).endingGame())
        assertNull("no game", playing(loaded("talk"), board(Phase.In)).endingGame())
        assertNull("Scores off", playing(live, board(Phase.In), scores = false).endingGame())
        assertNull("nothing loaded", stateAt(now, board = board(Phase.In)).endingGame())
    }

    @Test
    fun `behind live it goes by the game as the listener is shown it, so a final not yet heard is not told`() {
        val behind = playing(live, board(Phase.Post)).copy(hold = HeldGame("mbball", game(Phase.In)))

        assertEquals(key, behind.endingGame())
        assertNull("held after the game was over", behind.copy(hold = HeldGame("mbball", game(Phase.Post))).endingGame())
    }

    private fun playing(item: Playable, board: Board, scores: Boolean = true): CoreState = stateAt(now, scores = scores, board = board).copy(playing = NowPlaying(item))

    private fun board(phase: Phase): Board = Board(mapOf(topicsOf("mbball").single() to TopicState.Current(listOf(game(phase)))))

    private fun game(phase: Phase): FeedEvent = FeedEvent(uid = "s:40~e:1", start = start, phase = phase, shortDetail = "", teams = listOf(team("Oklahoma State"), team("Oklahoma")))

    private fun team(location: String): FeedTeam = FeedTeam(id = location, location = location, shortDisplayName = location, abbreviation = location, score = "0")
}
