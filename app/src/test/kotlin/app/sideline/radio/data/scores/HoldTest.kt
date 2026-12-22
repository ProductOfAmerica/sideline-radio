package app.sideline.radio.data.scores

import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.CoreTurn
import app.sideline.radio.core.ListenerChoices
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
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val MENS = topicsOf("mbball").single()

/** The playing game's hold: when it holds ([Listening]), what the core freezes ([CoreState.hold]), and what a hold shows ([HeldGame]). */
class HoldTest {

    private val game = checkNotNull(okState(Instant.parse("2026-12-12T19:31:00Z")).feedKey)
    private val t0 = Instant.parse("2026-12-12T20:00:00Z")

    @Test
    fun `a stream with a live window is live at its edge, held behind it from that moment, and released back at it`() {
        val atEdge = playing(window = true).through(ListenEvent.Edge(LiveEdge.AtEdge, at(3.seconds)))
        assertNull(atEdge.holdSince)

        val behind = atEdge.through(ListenEvent.Edge(LiveEdge.Behind, at(60.seconds)))
        assertEquals(at(60.seconds), behind.holdSince)
        // Behind and still read so: held from when it fell behind.
        assertEquals(at(60.seconds), behind.through(ListenEvent.Edge(LiveEdge.Behind, at(90.seconds))).holdSince)

        assertNull(behind.through(ListenEvent.Edge(LiveEdge.AtEdge, at(120.seconds))).holdSince)
    }

    @Test
    fun `paused, buffering, reconnecting or failed, either kind of stream is held from that moment`() {
        for (window in listOf(true, false)) {
            val live = playing(window).through(ListenEvent.Edge(LiveEdge.AtEdge, at(3.seconds)))
            val stopped = live.through(ListenEvent.Playing(playing = false, at(30.seconds)))
            assertEquals("window $window", at(30.seconds), stopped.holdSince)
            // A second report of not playing does not move the moment.
            assertEquals("window $window", at(30.seconds), stopped.through(ListenEvent.Playing(playing = false, at(40.seconds))).holdSince)
        }
    }

    @Test
    fun `a stream with a live window resumed stays held until it reads at its edge`() {
        val paused = playing(window = true).through(ListenEvent.Edge(LiveEdge.AtEdge, at(3.seconds)), ListenEvent.Playing(playing = false, at(30.seconds)), ListenEvent.Edge(LiveEdge.Behind, at(45.seconds)))
        val resumed = paused.through(ListenEvent.Playing(playing = true, at(90.seconds)))
        assertEquals(at(30.seconds), resumed.holdSince)

        assertNull(resumed.through(ListenEvent.Edge(LiveEdge.AtEdge, at(95.seconds))).holdSince)
    }

    @Test
    fun `a stream with a live window not read yet is as it was`() {
        // Just started, so held while it connected, and still not read once it plays.
        assertEquals(at(0.seconds), playing(window = true).holdSince)
        val live = playing(window = true).through(ListenEvent.Edge(LiveEdge.AtEdge, at(3.seconds)), ListenEvent.Edge(LiveEdge.Unknown, at(4.seconds)))
        assertNull(live.holdSince)
    }

    @Test
    fun `a radio stream is live while the time it was not playing after it first played is under the Jump to live threshold`() {
        // Connected in 2 s: live once it plays.
        assertNull(playing(window = false).holdSince)

        // Stalls of 6 s and 3.9 s: 9.9 s behind, live.
        val stalled = playing(window = false).through(
            ListenEvent.Playing(playing = false, at(10.seconds)),
            ListenEvent.Playing(playing = true, at(16.seconds)),
            ListenEvent.Playing(playing = false, at(20.seconds)),
            ListenEvent.Playing(playing = true, Instant.parse("2026-12-12T20:00:23.900Z")),
        )
        assertNull(stalled.holdSince)

        // One more stall reaches 10 s: held from when it began, and still held playing again from buffered audio.
        val behind = stalled.through(ListenEvent.Playing(playing = false, at(30.seconds)), ListenEvent.Playing(playing = true, at(31.seconds)))
        assertEquals(at(30.seconds), behind.holdSince)
        assertEquals(at(30.seconds), behind.through(ListenEvent.Playing(playing = false, at(40.seconds)), ListenEvent.Playing(playing = true, at(41.seconds))).holdSince)
    }

    @Test
    fun `a radio stream connected afresh is released, held from that moment while it connects, and live once it plays`() {
        val behind = playing(window = false).through(ListenEvent.Playing(playing = false, at(10.seconds)), ListenEvent.Playing(playing = true, at(25.seconds)))
        assertEquals(at(10.seconds), behind.holdSince)

        // The player sees a new connection as a new item.
        val fresh = behind.through(ListenEvent.Item(game, window = false, at(60.seconds)))
        assertEquals(at(60.seconds), fresh.holdSince)
        assertNull(fresh.through(ListenEvent.Playing(playing = true, at(62.seconds))).holdSince)
    }

    @Test
    fun `a radio stream started again after the network was lost is live once it plays, however long it took to connect`() {
        // Its buffer plays out offline at 30 s; the reconnector starts it afresh at 36 s, a new item to the player, and
        // the network is back only in time for it to play at 86 s.
        val back = playing(window = false).through(
            ListenEvent.Playing(playing = false, at(30.seconds)),
            ListenEvent.Item(game, window = false, at(36.seconds)),
            ListenEvent.Playing(playing = true, at(86.seconds)),
        )
        assertNull(back.holdSince)

        // What it does not play after that still counts.
        assertEquals(at(100.seconds), back.through(ListenEvent.Playing(playing = false, at(100.seconds)), ListenEvent.Playing(playing = true, at(111.seconds))).holdSince)
    }

    @Test
    fun `a radio stream its player connects again inside the item is live once it plays, however long the network was lost`() {
        // The phone's order. Playing from 2 s; the network goes at 20 s and the buffer plays out at 60 s. The player's own
        // loader then opens the stream again from its start, fails while there is no network, and opens it again until
        // one connects; it plays at 71 s. No new item: the reconnector starts one only once the player fails.
        val back = playing(window = false).through(
            ListenEvent.Playing(playing = false, at(60.seconds)),
            ListenEvent.Connecting(at(60.seconds)),
            ListenEvent.Connecting(at(61.seconds)),
            ListenEvent.Connecting(at(63.seconds)),
            ListenEvent.Connecting(at(66.seconds)),
            ListenEvent.Playing(playing = true, at(71.seconds)),
        )
        assertEquals(at(60.seconds), playing(window = false).through(ListenEvent.Playing(playing = false, at(60.seconds)), ListenEvent.Connecting(at(60.seconds))).holdSince)
        assertNull(back.holdSince)

        // A stall that ends on the same connection still counts.
        assertEquals(at(100.seconds), back.through(ListenEvent.Playing(playing = false, at(100.seconds)), ListenEvent.Playing(playing = true, at(111.seconds))).holdSince)
        // So does one behind live before the connection ended: what the new connection plays is live.
        val behind = playing(window = false).through(ListenEvent.Playing(playing = false, at(10.seconds)), ListenEvent.Playing(playing = true, at(25.seconds)))
        assertEquals(at(10.seconds), behind.holdSince)
        assertNull(behind.through(ListenEvent.Playing(playing = false, at(60.seconds)), ListenEvent.Connecting(at(60.seconds)), ListenEvent.Playing(playing = true, at(62.seconds))).holdSince)
    }

    @Test
    fun `changed, stopped or ended, the hold is released, but a radio stream that ends is reconnecting`() {
        val heldWindow = playing(window = true).through(ListenEvent.Edge(LiveEdge.Behind, at(30.seconds)))
        val heldRadio = playing(window = false).through(ListenEvent.Playing(playing = false, at(30.seconds)))

        assertNull(heldWindow.through(ListenEvent.Item(game = null, window = false, at(40.seconds))).holdSince)
        assertNull(heldWindow.through(ListenEvent.Ended(at(40.seconds))).holdSince)
        assertEquals(at(30.seconds), heldRadio.through(ListenEvent.Ended(at(40.seconds))).holdSince)
    }

    @Test
    fun `an item with no game in the feed is never held`() {
        val noGame = Listening().through(ListenEvent.Item(game = null, window = true, at(0.seconds)), ListenEvent.Playing(playing = false, at(5.seconds)), ListenEvent.Edge(LiveEdge.Behind, at(6.seconds)))
        assertNull(noGame.holdSince)
    }

    @Test
    fun `the ear's lag is dropped by a stop, a new connection and a new item, and kept by the live edge`() {
        val measured = playing(window = true).through(ListenEvent.EarLag(15.seconds, at(12.seconds)))
        assertEquals(15.seconds, measured.earLag)
        assertEquals(15.seconds, measured.through(ListenEvent.Edge(LiveEdge.Behind, at(20.seconds))).earLag)

        assertNull(measured.through(ListenEvent.Playing(playing = false, at(20.seconds))).earLag)
        assertNull(measured.through(ListenEvent.Connecting(at(20.seconds))).earLag)
        assertNull(measured.through(ListenEvent.Item(game, window = true, at(20.seconds))).earLag)
    }

    @Test
    fun `held, a game shows as it was on every row of it, beating a newer feed and a result posted since, without the live mark`() {
        val heldEvent = okStateGame().copy(phase = Phase.In, shortDetail = "12:34 - 1st", teams = okStateGame().teams.map { team -> team.copy(score = if (team.location == "Oklahoma State") "30" else "28") })
        val later = heldEvent.copy(shortDetail = "Final", phase = Phase.Post, teams = heldEvent.teams.map { team -> team.copy(score = if (team.location == "Oklahoma State") "71" else "64") })
        val board = Board(mapOf(MENS to TopicState.Current(listOf(later))))
        val hold = HeldGame("mbball", heldEvent)
        val at = Instant.parse("2026-12-12T21:30:00Z")
        val onAir = { held: HeldGame? -> okState(at, board = board, hold = held) }
        val posted = { held: HeldGame? -> okState(at, result = GameResult(teamScore = "71", opponentScore = "64", status = "W"), board = Board(), hold = held) }
        assertTrue(posted(null).status is BroadcastStatus.Final)

        for (row in listOf(onAir, posted)) {
            val listed = row(null).status::class.simpleName
            val shown = row(hold)
            assertTrue(listed, shown.status is BroadcastStatus.OnAir)
            assertEquals(listed, GameScore(home = "30", away = "28", ScoreState.Held("12:34 - 1st")), shown.gameScore)
        }
        assertEquals(GameScore(home = "30", away = "28", ScoreState.Held("12:34 - 1st")), game.scoreOn(board, hold))
        // Let go, the feed shows again.
        assertEquals(GameScore(home = "71", away = "64", ScoreState.Final), onAir(null).gameScore)
    }

    @Test
    fun `a hold is of the feed's event, so both crews' rows of the game hold it, and other games' rows are as the feed has them`() {
        val now = Instant.parse("2026-12-12T23:46:56Z")
        val events = eventsOf(scoreboardEveningCheckpoint())
        fun crews(board: Board, hold: HeldGame? = null) = listOf("msstate:allaccess-Live-8011", "marquette:allaccess-Live-451", "saintlouisu:allaccess-Live-451")
            .map { id -> scoreboardEveningLiveList().rowsAt(now, board = board, hold = hold).single { row -> row.id == id } }
        val before = Board(mapOf(MENS to TopicState.Current(events)))
        val held = checkNotNull(before.toHold(checkNotNull(crews(Board())[0].feedKey)))
        // A basket in each game after the hold began.
        val scored = events.map { event -> event.copy(shortDetail = "18:00 - 1st", teams = event.teams.map { team -> team.copy(score = "${team.score.toInt() + 2}") }) }
        val after = Board(mapOf(MENS to TopicState.Current(scored)))

        assertEquals(
            listOf(
                GameScore(home = "3", away = "0", ScoreState.Held(detail = "19:34 - 1st")),
                GameScore(home = "0", away = "3", ScoreState.Held(detail = "19:34 - 1st")),
                GameScore(home = "14", away = "14", ScoreState.Current(detail = "18:00 - 1st")),
            ),
            crews(after, held).map { crew -> crew.gameScore },
        )
    }

    @Test
    fun `a hold outlives a dead connection, and let go with none it shows as of when the feed was last current`() {
        val inPlay = okStateGame().copy(phase = Phase.In, shortDetail = "12:34 - 1st")
        val heard = Instant.parse("2026-12-12T20:10:00Z")
        val dead = Board(mapOf(MENS to TopicState.Stale(LastSeen(listOf(inPlay), heard))))
        val onAir = Instant.parse("2026-12-12T20:30:00Z")

        assertEquals(ScoreState.Held("12:34 - 1st"), okState(onAir, board = dead, hold = HeldGame("mbball", inPlay)).gameScore?.state)
        assertEquals(ScoreState.AsOf(heard), okState(onAir, board = dead).gameScore?.state)
    }

    @Test
    fun `a hold is kept to its sport, and freezes nothing while the feed has no such game`() {
        val inPlay = okStateGame().copy(phase = Phase.In, shortDetail = "12:34 - 1st")
        val board = Board(mapOf(MENS to TopicState.Current(listOf(inPlay))))
        assertEquals(ScoreState.Current("12:34 - 1st"), okState(Instant.parse("2026-12-12T20:30:00Z"), board = board, hold = HeldGame("wbball", inPlay)).gameScore?.state)
        assertNull(Board().toHold(game))
    }

    @Test
    fun `the core holds the game as its listener last heard it, not as the board has it when the hold begins`() {
        val inPlay = okStateGame().copy(phase = Phase.In, shortDetail = "12:34 - 1st")
        val later = inPlay.copy(shortDetail = "10:00 - 1st")
        val holds = CoreState(now = at(0.seconds), board = current(inPlay)).statesAfter(
            // Connecting: held.
            heard(CoreEvent.Listened(ListenEvent.Item(game, window = false, at(0.seconds)))),
            shows(current(later)),
            // A radio stream playing at once is live, but how far behind the ear is is not known yet.
            heard(CoreEvent.Listened(ListenEvent.Playing(playing = true, at(2.seconds)))),
            // A second: the later game has been heard.
            heard(CoreEvent.Listened(ListenEvent.EarLag(1.seconds, at(4.seconds)))),
            // Paused: held, as heard.
            heard(CoreEvent.Listened(ListenEvent.Playing(playing = false, at(30.seconds)))),
        ).map { state -> state.hold }
        // With the lag not measured the game reads as held, though the listener is live: a result posted then shows.
        assertEquals(listOf(HeldGame("mbball", inPlay), HeldGame("mbball", inPlay), HeldGame("mbball", inPlay, hidesResult = false), null, HeldGame("mbball", later)), holds)
    }

    @Test
    fun `a hold that begins before the topics have its game freezes it as they first have it`() {
        val inPlay = okStateGame().copy(phase = Phase.In, shortDetail = "12:34 - 1st")
        val holds = CoreState(now = at(0.seconds)).statesAfter(
            heard(CoreEvent.Listened(ListenEvent.Item(game, window = true, at(0.seconds)))),
            shows(current()),
            shows(current(inPlay)),
            shows(current(inPlay.copy(shortDetail = "10:00 - 1st"))),
        ).map { state -> state.hold }
        assertEquals(listOf(null, null, HeldGame("mbball", inPlay), HeldGame("mbball", inPlay)), holds)
    }

    @Test
    fun `the core's rows show its hold, and the media service ending lets it go`() {
        val inPlay = okStateGame().copy(phase = Phase.In, shortDetail = "12:34 - 1st")
        val start = CoreState(now = at(0.seconds), choices = ListenerChoices(stars = emptySet(), switches = Switches(scores = true, tipOffReminders = false)), board = current(inPlay))
        val (held, scored, ended) = start.statesAfter(
            heard(CoreEvent.Listened(ListenEvent.Item(game, window = false, at(0.seconds)))),
            shows(current(inPlay.copy(shortDetail = "10:00 - 1st"))),
            heard(CoreEvent.Listened(ListenEvent.Item(game = null, window = false, at(40.seconds)))),
        )
        fun shown(state: CoreState) = checkNotNull(state.shownAs).present(okStateFacts(), state).gameScore?.state
        assertEquals(ScoreState.Held("12:34 - 1st"), shown(held))
        assertEquals(ScoreState.Held("12:34 - 1st"), shown(scored))
        assertEquals(ScoreState.Current("10:00 - 1st"), shown(ended))
    }

    private fun at(offset: Duration) = t0.plus(offset)

    private fun Listening.through(vararg events: ListenEvent) = events.fold(this) { listening, event -> listening.after(event) }

    // A live item, connected and playing from t0 + 2 s.
    private fun playing(window: Boolean) = Listening().through(ListenEvent.Item(game, window, at(0.seconds)), ListenEvent.Playing(playing = true, at(2.seconds)))

    /** The states [moves] leave, taken in order from this one, a second apart. */
    private fun CoreState.statesAfter(vararg moves: Move): List<CoreState> = moves.toList().runningFold(this) { state, move -> state.turnOf(move, state.now.plus(1.seconds)).state }.drop(1)

    /** The turn of [move] at [at]. */
    private fun CoreState.turnOf(move: Move, at: Instant): CoreTurn = when (move) {
        is Move.Heard -> reduce(this, move.event, at)
        is Move.Shows -> boardTurn(move.board, at)
    }

    /** The turn of [event]. */
    private fun heard(event: CoreEvent): Move = Move.Heard(event)

    /** The turn in which the live scores' socket comes to show [board]. */
    private fun shows(board: Board): Move = Move.Shows(board)

    private fun current(vararg events: FeedEvent) = Board(mapOf(MENS to TopicState.Current(events.toList())))

    /** What happens to the core in a step of [statesAfter]. */
    private sealed interface Move {
        data class Heard(val event: CoreEvent) : Move

        data class Shows(val board: Board) : Move
    }
}
