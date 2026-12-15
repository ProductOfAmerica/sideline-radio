package app.sideline.radio.data.scores

import app.sideline.radio.core.Followed
import app.sideline.radio.core.wants
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.api.DateInfo
import app.sideline.radio.data.api.GameResult
import app.sideline.radio.data.rowsAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val MENS = topicsOf("mbball").single()
private val WOMENS = topicsOf("wbball").single()

/** Which topics a screen's rows want, and how the wants of every screen add up, with the linger. */
class DemandTest {

    private val game = okStateGame()
    private val inPlay = game.copy(phase = Phase.In, shortDetail = "2:10 - 2nd", teams = listOf(FeedTeam(id = "197", location = "Oklahoma State", shortDisplayName = "Oklahoma St", abbreviation = "OKST", score = "60"), FeedTeam(id = "201", location = "Oklahoma", shortDisplayName = "Oklahoma", abbreviation = "OU", score = "58")))
    private val over = game.copy(phase = Phase.Post, shortDetail = "Final", teams = listOf(FeedTeam(id = "197", location = "Oklahoma State", shortDisplayName = "Oklahoma St", abbreviation = "OKST", score = "71"), FeedTeam(id = "201", location = "Oklahoma", shortDisplayName = "Oklahoma", abbreviation = "OU", score = "64")))

    // Oklahoma State v Oklahoma at 19:30Z: due from 18:30Z, its broadcast open from 18:30Z to 00:00Z.
    private val due = Instant.parse("2026-12-12T18:30:00Z")

    // After the game ended and before Varsity Network's broadcast does: on air by Varsity Network, with no result.
    private val afterTheGame = Instant.parse("2026-12-12T21:40:00Z")
    private val ended = okState(afterTheGame)

    @Test
    fun `a game on air wants its sport's topic, with nothing on the board yet, waiting, or refused`() {
        assertTrue(ended.status is BroadcastStatus.OnAir)

        for (board in listOf(Board(), Board(mapOf(MENS to TopicState.Waiting)), Board(mapOf(MENS to TopicState.Missing("rc 404"))))) {
            assertEquals(Wants(setOf(MENS), changesAt = null), listOf(ended).wants(board, afterTheGame))
        }
    }

    @Test
    fun `a broadcast open before its game is due wants nothing until it is due, START_WINDOW before the start, and says when`() {
        // Its broadcast opens an hour before the game, so is due as it opens: the game put at 21:00Z instead.
        val items = liveList().map { item -> if (item.contentUid == OK_STATE) item.copy(game = item.game?.copy(dateInfo = DateInfo(startDateTime = Instant.parse("2026-12-12T21:00:00Z")))) else item }
        val later = items.rowsAt(Instant.parse("2026-12-12T18:45:00Z")).single { it.id == OK_STATE }
        val dueLater = Instant.parse("2026-12-12T20:00:00Z")
        assertTrue(later.status is BroadcastStatus.Pregame)

        assertEquals(Wants(emptySet(), changesAt = dueLater), listOf(later).wants(Board(), Instant.parse("2026-12-12T18:45:00Z")))
        assertEquals(Wants(setOf(MENS), changesAt = null), listOf(later).wants(Board(), dueLater))
        // Its own: due already at its opening.
        assertEquals(Wants(setOf(MENS), changesAt = null), listOf(okState(due)).wants(Board(), due))
    }

    @Test
    fun `a game played live wants what a row of it on air wants, its hold included`() {
        val key = checkNotNull(ended.feedKey)
        val held = HeldGame("mbball", inPlay)
        val boards = listOf(Board() to null, current(inPlay) to null, current(over) to null, stale(over, afterTheGame) to null, current(over) to held)
        for ((board, hold) in boards) {
            assertEquals("$board, $hold", listOf(ended).wants(board, afterTheGame, hold), key.wants(board, afterTheGame, hold))
        }
        // Held in play, its topic is still wanted though the feed has the final.
        assertEquals(setOf(MENS), key.wants(current(over), afterTheGame, held).topics)
        // Played before the game is due: wanted from then.
        assertEquals(Wants(emptySet(), changesAt = due), key.wants(Board(), due.minus(60.seconds)))
    }

    @Test
    fun `the core's follower wants what its rows want and what the game played live wants, until the sooner change of either`() {
        val key = checkNotNull(ended.feedKey)
        // Its game put at 21:00Z, so due at 20:00Z, while the game played live is due at 18:30Z.
        val items = liveList().map { item -> if (item.contentUid == OK_STATE) item.copy(game = item.game?.copy(dateInfo = DateInfo(startDateTime = Instant.parse("2026-12-12T21:00:00Z")))) else item }
        val rows = listOf(items.rowsAt(Instant.parse("2026-12-12T18:45:00Z")).single { it.id == OK_STATE })
        val dueLater = Instant.parse("2026-12-12T20:00:00Z")
        val both = Followed(rows, playing = key)

        assertEquals(Wants(emptySet(), changesAt = due), both.wants(Board(), due.minus(60.seconds), hold = null))
        assertEquals(Wants(setOf(MENS), changesAt = dueLater), both.wants(Board(), due, hold = null))
        assertEquals(rows.wants(Board(), due), Followed(rows).wants(Board(), due, hold = null))
        assertEquals(key.wants(Board(), due), Followed(playing = key).wants(Board(), due, hold = null))
    }

    @Test
    fun `a broadcast not open, a result posted, a replay, and a broadcast with no key want nothing, whatever the board holds`() {
        val rows = listOf(
            okState(Instant.parse("2026-12-12T18:00:00Z")),
            okState(afterTheGame, result = GameResult(teamScore = "70", opponentScore = "66", status = "W")),
            okState(afterTheGame, live = false),
            ended.copy(feedKey = null),
        )
        assertEquals(
            listOf(BroadcastStatus.StartsAt::class, BroadcastStatus.Final::class, BroadcastStatus.Replay::class, BroadcastStatus.OnAir::class),
            rows.map { it.status::class },
        )

        for (board in listOf(Board(), current(inPlay))) {
            assertEquals(Wants(emptySet(), changesAt = null), rows.wants(board, afterTheGame))
        }
    }

    @Test
    fun `a game over with no result from Varsity Network wants its topic until the board holds it current, then its final stays without it`() {
        // Seen with no connection: wanted.
        assertEquals(setOf(MENS), listOf(ended).wants(Board(), afterTheGame).topics)

        // Final on the board: nothing to wait for, and the final shows.
        assertEquals(emptySet<String>(), listOf(ended).wants(current(over), afterTheGame).topics)
        // Once the topic is let go it is kept, stale: still final, still not wanted, until Varsity Network's own takes over.
        val letGo = stale(over, at = afterTheGame)
        assertEquals(emptySet<String>(), listOf(ended).wants(letGo, afterTheGame.plus(600.seconds)).topics)
        assertEquals(GameScore(home = "71", away = "64", state = ScoreState.Final), okState(afterTheGame, board = letGo).gameScore)
        val posted = okState(afterTheGame, result = GameResult(teamScore = "71", opponentScore = "64", status = "W"), board = letGo)
        assertNull(posted.gameScore)
    }

    @Test
    fun `a game over by Varsity Network's clock but in play on the board is wanted by the in-play rule, current or stale`() {
        assertEquals(setOf(MENS), listOf(ended).wants(current(inPlay), afterTheGame).topics)
        assertEquals(setOf(MENS), listOf(ended).wants(stale(inPlay, at = afterTheGame), afterTheGame).topics)
    }

    @Test
    fun `a game the feed does not hold, once its topic was current since the game was due, has nothing to wait for`() {
        val absent = listOf(over.copy(uid = "s:40~l:41~e:1", start = Instant.parse("2026-12-12T23:30:00Z")))

        assertEquals(emptySet<String>(), listOf(ended).wants(Board(mapOf(MENS to TopicState.Current(absent))), afterTheGame).topics)
        // Let go, kept: the same, so a screen does not take the topic up again.
        assertEquals(emptySet<String>(), listOf(ended).wants(Board(mapOf(MENS to TopicState.Stale(LastSeen(absent, at = due)))), afterTheGame).topics)
        // Current only before the game was due: the game may have been added since.
        assertEquals(setOf(MENS), listOf(ended).wants(Board(mapOf(MENS to TopicState.Stale(LastSeen(absent, at = due.minus(1.seconds))))), afterTheGame).topics)
    }

    @Test
    fun `a game the feed has called off, once its topic was current since the game was due, has nothing to wait for`() {
        val calledOff = eventsOf(calledOffScoreboard())
        val onAir = canceledKey(ended)

        assertEquals(emptySet<String>(), listOf(onAir).wants(Board(mapOf(MENS to TopicState.Current(calledOff))), afterTheGame).topics)
        assertEquals(emptySet<String>(), listOf(onAir).wants(Board(mapOf(MENS to TopicState.Stale(LastSeen(calledOff, at = afterTheGame)))), afterTheGame).topics)
        // Before the board has been current, it is wanted, as any game due is.
        assertEquals(setOf(MENS), listOf(onAir).wants(Board(), afterTheGame).topics)
    }

    @Test
    fun `a screen's rows want each sport's topic once, for every game that wants it`() {
        // The scoreboard recording's Live list at 20:25Z: games on air and in play, and games later.
        val at = Instant.parse("2026-12-12T20:25:48Z")
        val rows = scoreboardLiveList().rowsAt(at)

        assertEquals(Wants(setOf(MENS), changesAt = null), rows.wants(Board(mapOf(MENS to TopicState.Current(eventsOf(scoreboardEndCheckpoint())))), at))
    }

    @Test
    fun `a football broadcast wants both groups' topics until one is current without its game, then the other alone`() {
        // South Dakota at Tarleton State, on group 81's topic, on air at the end of its recording.
        val at = Instant.parse("2026-12-13T01:58:45Z")
        val southDakota = topicBroadcasts().rowsAt(at).single { it.id == "usd:allaccess-Live-2092" }
        val (fbs, fcs) = topicsOf("football")
        val fbsGames = TopicState.Current(eventsOf(RECORDINGS.single { it.topic == fbs }.endCheckpoint()))

        assertEquals(Wants(setOf(fbs, fcs), changesAt = null), listOf(southDakota).wants(Board(), at))
        assertEquals(setOf(fcs), listOf(southDakota).wants(Board(mapOf(fbs to fbsGames, fcs to TopicState.Waiting)), at).topics)
        assertEquals(setOf(fcs), listOf(southDakota).wants(Board(mapOf(fbs to fbsGames, fcs to TopicState.Current(eventsOf(RECORDINGS.single { it.topic == fcs }.endCheckpoint())))), at).topics)
    }

    @Test
    fun `a topic stays followed while any screen wants it, and lingers once none does, then is let go`() {
        val at = Instant.parse("2026-12-12T21:00:00Z")
        val both = Demand(scoresOn = true)
            .after(DemandEvent.Want(wanter = 1, setOf(MENS), at))
            .after(DemandEvent.Want(wanter = 2, setOf(MENS, WOMENS), at))

        val one = both.after(DemandEvent.End(wanter = 2, at))
        assertEquals(setOf(MENS, WOMENS), one.topics())
        assertEquals(mapOf(WOMENS to at + LINGER), one.lingering)

        val none = one.after(DemandEvent.Want(wanter = 1, emptySet(), at.plus(1.seconds)))
        assertEquals(at + LINGER, none.lingerEnds())
        assertEquals(setOf(MENS, WOMENS), none.after(DemandEvent.LingerDue(at + LINGER.minus(1.milliseconds))).topics())
        assertEquals(setOf(MENS), none.after(DemandEvent.LingerDue(at + LINGER)).topics())
        assertEquals(Demand(scoresOn = true, wanters = mapOf(1 to emptySet())), none.after(DemandEvent.LingerDue(at.plus(1.seconds) + LINGER)))
        assertNull(Demand(scoresOn = true).lingerEnds())
    }

    @Test
    fun `a screen made again within the linger, as after a rotation, takes up its topic again with no gap`() {
        val at = Instant.parse("2026-12-12T21:00:00Z")
        val gone = Demand(scoresOn = true).after(DemandEvent.Want(wanter = 1, setOf(MENS), at)).after(DemandEvent.End(wanter = 1, at))
        assertEquals(setOf(MENS), gone.topics())

        val back = gone.after(DemandEvent.Want(wanter = 2, setOf(MENS), at.plus((LINGER.inWholeMilliseconds / 2).milliseconds)))

        assertEquals(Demand(scoresOn = true, wanters = mapOf(2 to setOf(MENS))), back)
        assertNull(back.lingerEnds())
        // The setting read again unchanged, as it is when another switch changes, keeps the linger.
        assertEquals(gone, gone.after(DemandEvent.Switched(on = true)))
    }

    @Test
    fun `with scores off nothing is followed, and switching them on follows what a screen wants`() {
        val at = Instant.parse("2026-12-12T21:00:00Z")
        val shown = Demand(scoresOn = false).after(DemandEvent.Want(wanter = 1, setOf(MENS), at))
        assertEquals(emptySet<String>(), shown.topics())

        assertEquals(setOf(MENS), shown.after(DemandEvent.Switched(on = true)).topics())
        assertEquals(emptySet<String>(), shown.after(DemandEvent.Switched(on = true)).after(DemandEvent.Switched(on = false)).topics())
    }

    @Test
    fun `switching scores on within the linger of a screen left follows nothing no screen wants`() {
        val at = Instant.parse("2026-12-12T21:00:00Z")
        val within = at.plus((LINGER.inWholeMilliseconds / 2).milliseconds)

        // Left with scores off: Live shown with the switch off, then Settings opened, where it is switched on.
        val leftWhileOff = Demand(scoresOn = false).after(DemandEvent.Want(wanter = 1, setOf(MENS), at)).after(DemandEvent.End(wanter = 1, at))
        assertEquals(emptySet<String>(), leftWhileOff.after(DemandEvent.Switched(on = true)).topics())
        assertNull(leftWhileOff.after(DemandEvent.Switched(on = true)).lingerEnds())

        // Left with scores on, switched off and on again within the linger.
        val leftWhileOn = Demand(scoresOn = true).after(DemandEvent.Want(wanter = 1, setOf(MENS), at)).after(DemandEvent.End(wanter = 1, at))
        assertEquals(emptySet<String>(), leftWhileOn.after(DemandEvent.Switched(on = false)).after(DemandEvent.Switched(on = true)).topics())

        // A screen shown again then still wants its topic.
        assertEquals(setOf(MENS), leftWhileOff.after(DemandEvent.Switched(on = true)).after(DemandEvent.Want(wanter = 2, setOf(MENS), within)).topics())
    }

    @Test
    fun `the game-time service runs while a widget game is due or in play, and not past its final, a feed without it, or its broadcast's end`() {
        val beforeDue = due.minus(60.seconds)
        val absent = listOf(over.copy(uid = "s:40~l:41~e:1", start = Instant.parse("2026-12-12T23:30:00Z")))
        // Oklahoma State's broadcast ends at 00:00Z.
        val broadcastEnds = Instant.parse("2026-12-13T00:00:00Z")
        val refused = Board(mapOf(MENS to TopicState.Missing("rc 404")))

        assertFalse(listOf(okState(beforeDue)).keepsGameTime(Board(), beforeDue))
        assertTrue(listOf(okState(due)).keepsGameTime(Board(), due))
        assertTrue(listOf(ended).keepsGameTime(current(inPlay), afterTheGame))
        assertFalse(listOf(ended).keepsGameTime(current(over), afterTheGame))
        // Called off or postponed: the feed leaves the game out. Or the feed has no such game.
        assertFalse(listOf(canceledKey(ended)).keepsGameTime(Board(mapOf(MENS to TopicState.Current(eventsOf(calledOffScoreboard())))), afterTheGame))
        assertFalse(listOf(ended).keepsGameTime(Board(mapOf(MENS to TopicState.Current(absent))), afterTheGame))
        // A topic never current runs to the broadcast's end, and no further.
        assertTrue(listOf(okState(broadcastEnds.minus(1.seconds))).keepsGameTime(refused, broadcastEnds.minus(1.seconds)))
        assertFalse(listOf(okState(broadcastEnds)).keepsGameTime(refused, broadcastEnds))
    }

    private fun current(event: FeedEvent) = Board(mapOf(MENS to TopicState.Current(listOf(event))))

    private fun stale(event: FeedEvent, at: Instant) = Board(mapOf(MENS to TopicState.Stale(LastSeen(listOf(event), at))))
}
