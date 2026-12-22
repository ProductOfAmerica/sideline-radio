package app.sideline.radio.data.scores

import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.CoreStep
import app.sideline.radio.core.CoreTurn
import app.sideline.radio.core.ListenerChoices
import app.sideline.radio.core.SurfaceEvent
import app.sideline.radio.core.Switches
import app.sideline.radio.core.boardTurn
import app.sideline.radio.core.present
import app.sideline.radio.core.reduce
import app.sideline.radio.core.shownAs
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.api.GameResult
import app.sideline.radio.data.rowsAt
import app.sideline.radio.rules.LiveEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val TOPIC = topicsOf("mbball").single()

private const val CLOCK = "12:34 - 1st"

/** The playing game's changes, which show once its listener has heard them ([Heard]). Times are from a start at [t0]. */
class HeardTest {

    private val game = checkNotNull(okState(Instant.parse("2026-12-12T19:31:00Z")).feedKey)
    private val t0 = Instant.parse("2026-12-12T20:00:00Z")

    @Test
    fun `a change shows once the lag has passed since it arrived, and the core wakes then`() {
        val changed = playing().shows(board(scored(12)), 20.seconds)
        assertEquals(current(10), changed.state.score())
        assertEquals(listOf(CoreStep.WakeAt(t0 + 28.seconds)), changed.steps.filterIsInstance<CoreStep.WakeAt>())

        val early = changed.state.woke(27_999.milliseconds)
        assertEquals(current(10), early.score())

        val due = early.woke(28.seconds)
        assertEquals(current(12), due.score())
        assertNull(due.hold)
    }

    @Test
    fun `changes come out one at a time, each the lag after its own arrival`() {
        val waiting = playing().shows(board(scored(12)), 20.seconds).state
            .shows(board(scored(14)), 23.seconds).state
            .shows(board(scored(17)), 26.seconds).state

        val first = waiting.woke(28.seconds)
        val second = first.woke(31.seconds)
        val third = second.woke(34.seconds)

        assertEquals(listOf(current(12), current(14), current(17)), listOf(first, second, third).map { state -> state.score() })
        assertEquals(t0 + 31.seconds, first.wakeAt)
    }

    @Test
    fun `a longer lag makes a waiting change wait longer, a shorter one shows what is due, and nothing shown is taken back`() {
        val waiting = playing().shows(board(scored(12)), 20.seconds).state

        val longer = waiting.listened(ListenEvent.EarLag(14.seconds, at(21.seconds)), 21.seconds)
        assertEquals(t0 + 34.seconds, longer.wakeAt)
        assertEquals(current(10), longer.woke(28.seconds).score())

        val shorter = longer.listened(ListenEvent.EarLag(2.seconds, at(29.seconds)), 29.seconds)
        assertEquals(current(12), shorter.score())

        assertEquals(current(12), shorter.listened(ListenEvent.EarLag(60.seconds, at(30.seconds)), 30.seconds).score())
    }

    @Test
    fun `with the lag not known nothing moves, and a waiting change shows the row as held`() {
        val unmeasured = playing(lag = null)
        assertEquals(current(10), unmeasured.score())

        val later = unmeasured.shows(board(scored(12)), 20.seconds).state.woke(1.hours)

        assertEquals(held(10), later.score())
    }

    @Test
    fun `paused with a change waiting, the game stays as heard however long it is`() {
        val paused = playing().shows(board(scored(12)), 20.seconds).state
            .listened(ListenEvent.Playing(playing = false, at(21.seconds)), 21.seconds)

        val later = paused.woke(100.seconds).woke(1.hours)

        assertEquals(held(10), later.score())
        assertNull(later.wakeAt)
    }

    @Test
    fun `back at the edge, what is older than the lag shows and what is newer waits`() {
        val behind = playing(window = true, lag = 16.seconds)
            .listened(ListenEvent.Edge(LiveEdge.Behind, at(15.seconds)), 15.seconds)
            .shows(board(scored(12)), 20.seconds).state
            .shows(board(scored(14)), 30.seconds).state
        assertEquals(held(10), behind.score())
        // The lag is still measured behind the edge, and past it nothing moves and nothing wakes for it.
        val still = behind.woke(38.seconds)
        assertEquals(held(10), still.score())
        assertNull(still.wakeAt)

        val back = behind.listened(ListenEvent.Edge(LiveEdge.AtEdge, at(40.seconds)), 40.seconds)

        assertEquals(current(12), back.score())
        assertEquals(current(14), back.woke(46.seconds).score())
    }

    @Test
    fun `another crew's broadcast of the game keeps what was heard, and another game starts from the board`() {
        val evening = Instant.parse("2026-12-12T23:46:56Z")
        val events = eventsOf(scoreboardEveningCheckpoint())
        val ids = listOf("msstate:allaccess-Live-8011", "marquette:allaccess-Live-451", "saintlouisu:allaccess-Live-451")
        val listed = scoreboardEveningLiveList().rowsAt(evening)
        val (mine, theirs, another) = ids.map { id -> checkNotNull(listed.single { row -> row.id == id }.feedKey) }
        val after = events.map { event -> event.copy(shortDetail = "18:00 - 1st") }
        fun CoreState.details() = scoreboardEveningLiveList().rowsAt(evening, board = board, hold = hold)
            .filter { row -> row.id in ids }.associate { row -> row.id to (row.gameScore?.state as? ScoreState.Current)?.detail }
        val changed = playing(board = board(*events.toTypedArray()), key = mine).shows(board(*after.toTypedArray()), 20.seconds).state

        // The other crew connects and plays; its own lag comes later than the change is old.
        val crew = changed.listened(ListenEvent.Item(theirs, window = false, at(21.seconds)), 21.seconds)
            .listened(ListenEvent.Playing(playing = true, at(22.seconds)), 22.seconds)
            .listened(ListenEvent.EarLag(8.seconds, at(23.seconds)), 23.seconds)
        assertEquals(changed.details(), crew.details())
        assertEquals("18:00 - 1st", crew.woke(28.seconds).details().getValue(ids[1]))

        val next = changed.listened(ListenEvent.Item(another, window = false, at(21.seconds)), 21.seconds)
        assertEquals(changed.board.toHold(another), next.hold)
        // The game left behind shows the board's at once.
        assertEquals("18:00 - 1st", next.details().getValue(ids[0]))
    }

    @Test
    fun `a result Varsity Network posts while the feed's final waits to be heard does not show`() {
        val posted = okStateFacts(result = GameResult(teamScore = "12", opponentScore = "0", status = "W"))
        fun CoreState.status() = checkNotNull(shownAs).present(posted, this).status
        val waiting = playing().shows(board(scored(12).copy(phase = Phase.Post, shortDetail = "Final")), 20.seconds).state

        assertTrue(waiting.status() is BroadcastStatus.OnAir)
        assertEquals(current(10), checkNotNull(waiting.shownAs).present(posted, waiting).gameScore)
        assertTrue(waiting.woke(28.seconds).status() is BroadcastStatus.Final)
    }

    @Test
    fun `a game the board first has while it plays shows at once`() {
        val state = playing(board = board()).shows(board(scored(10)), 20.seconds).state

        assertEquals(current(10), state.score())
        assertNull(state.hold)
    }

    @Test
    fun `a topic going stale waits its turn, then reads as of`() {
        val lost = Board(mapOf(TOPIC to TopicState.Stale(LastSeen(listOf(scored(10)), at(15.seconds)))))

        val waiting = playing().shows(lost, 20.seconds).state

        assertEquals(current(10), waiting.score())
        assertEquals(GameScore(home = "10", away = "0", ScoreState.AsOf(at(15.seconds))), waiting.woke(28.seconds).score())
    }

    private fun at(offset: Duration) = t0 + offset

    /** Oklahoma State v Oklahoma in play, Oklahoma State, its row's home side, on [points]. */
    private fun scored(points: Int): FeedEvent = okStateGame().let { game ->
        game.copy(phase = Phase.In, shortDetail = CLOCK, teams = game.teams.map { team -> team.copy(score = if (team.location == "Oklahoma State") "$points" else "0") })
    }

    private fun current(points: Int) = GameScore(home = "$points", away = "0", ScoreState.Current(CLOCK))

    private fun held(points: Int) = GameScore(home = "$points", away = "0", ScoreState.Held(CLOCK))

    private fun board(vararg events: FeedEvent) = Board(mapOf(TOPIC to TopicState.Current(events.toList())))

    /**
     * The core with [board] and [key]'s game live on a stream, connected at [t0], playing from two seconds after and, from
     * ten seconds after, its ear [lag] behind; a stream with a live [window] reads at its edge from three seconds after.
     */
    private fun playing(board: Board = board(scored(10)), lag: Duration? = 8.seconds, window: Boolean = false, key: FeedKey = game): CoreState {
        val choices = ListenerChoices(stars = emptySet(), switches = Switches(scores = true, tipOffReminders = false))
        val connected = CoreState(now = t0, choices = choices, board = board)
            .listened(ListenEvent.Item(key, window, t0), Duration.ZERO)
            .listened(ListenEvent.Playing(playing = true, at(2.seconds)), 2.seconds)
        val atEdge = if (window) connected.listened(ListenEvent.Edge(LiveEdge.AtEdge, at(3.seconds)), 3.seconds) else connected
        return if (lag == null) atEdge else atEdge.listened(ListenEvent.EarLag(lag, at(10.seconds)), 10.seconds)
    }

    private fun CoreState.listened(event: ListenEvent, offset: Duration): CoreState = reduce(this, CoreEvent.Listened(event), at(offset)).state

    /** The turn in which the live scores' socket comes to show [board]. */
    private fun CoreState.shows(board: Board, offset: Duration): CoreTurn = boardTurn(board, at(offset))

    private fun CoreState.woke(offset: Duration): CoreState = reduce(this, SurfaceEvent.Woke, at(offset)).state

    /** The score on Oklahoma State's row. */
    private fun CoreState.score(): GameScore? = checkNotNull(shownAs).present(okStateFacts(), this).gameScore
}
