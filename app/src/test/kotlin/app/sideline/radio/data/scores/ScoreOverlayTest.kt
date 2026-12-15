package app.sideline.radio.data.scores

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.GameResult
import app.sideline.radio.data.byStatus
import app.sideline.radio.data.present
import app.sideline.radio.data.rowsAt
import app.sideline.radio.data.withoutScores
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private const val MILWAUKEE = "uwmilwaukee:allaccess-Live-165"
private val MENS = topicsOf("mbball").single()
private val FBS = topicsOf("football")[0]
private val FCS = topicsOf("football")[1]

/** The feed's state put on Varsity Network's rows (ScoreFixtures). */
class ScoreOverlayTest {

    private val atCheckpoint = boardOf(scoreboardCheckpoint())
    private val atMarker = boardOf(scoreboardEndCheckpoint())

    // Oklahoma State v Oklahoma before tip-off; the feed's other phases are made from it.
    private val game = okStateGame()
    private val inPlay = game.copy(phase = Phase.In, shortDetail = "12:34 - 1st", teams = listOf(FeedTeam(id = "197", location = "Oklahoma State", shortDisplayName = "Oklahoma St", abbreviation = "OKST", score = "30"), FeedTeam(id = "201", location = "Oklahoma", shortDisplayName = "Oklahoma", abbreviation = "OU", score = "28")))
    private val over = game.copy(phase = Phase.Post, shortDetail = "Final", teams = listOf(FeedTeam(id = "197", location = "Oklahoma State", shortDisplayName = "Oklahoma St", abbreviation = "OKST", score = "71"), FeedTeam(id = "201", location = "Oklahoma", shortDisplayName = "Oklahoma", abbreviation = "OU", score = "64")))
    private val lastHeard = Instant.parse("2026-12-12T20:10:00Z")

    private val fbs = RECORDINGS.single { it.topic == FBS }
    private val fcs = RECORDINGS.single { it.topic == FCS }

    @Test
    fun `the status table, Varsity Network's status by the feed's phase, current or not`() {
        // Each shown with a board.
        val listed = { board: Board -> okState(Instant.parse("2026-12-12T18:00:00Z"), board = board) }
        val pregame = { board: Board -> okState(Instant.parse("2026-12-12T18:45:00Z"), board = board) }
        val onAir = { board: Board -> okState(Instant.parse("2026-12-12T19:31:00Z"), board = board) }
        val final = { board: Board -> okState(Instant.parse("2026-12-12T21:30:00Z"), result = GameResult(teamScore = "70", opponentScore = "66", status = "W"), board = board) }
        val replay = { board: Board -> okState(Instant.parse("2026-12-12T21:30:00Z"), live = false, board = board) }
        assertEquals(
            listOf(BroadcastStatus.StartsAt::class, BroadcastStatus.Pregame::class, BroadcastStatus.OnAir::class, BroadcastStatus.Final::class, BroadcastStatus.Replay::class),
            listOf(listed, pregame, onAir, final, replay).map { it(Board()).status::class },
        )
        val live = ScoreState.Current("12:34 - 1st")
        val asOf = ScoreState.AsOf(lastHeard)

        // Varsity Network's row, the feed's game, current: the status and score shown.
        val table: List<Triple<Pair<(Board) -> Matchup, FeedEvent>, Boolean, Pair<KClass<out BroadcastStatus>, GameScore?>>> = listOf(
            // Not open: Varsity Network decides listed.
            Triple(listed to game, true, BroadcastStatus.StartsAt::class to null),
            Triple(listed to inPlay, true, BroadcastStatus.StartsAt::class to null),
            Triple(listed to over, true, BroadcastStatus.StartsAt::class to null),
            Triple(listed to inPlay, false, BroadcastStatus.StartsAt::class to null),
            // Open before Varsity Network's start: the feed decides in play and over.
            Triple(pregame to game, true, BroadcastStatus.Pregame::class to null),
            Triple(pregame to inPlay, true, BroadcastStatus.OnAir::class to GameScore(home = "30", away = "28", state = live)),
            Triple(pregame to over, true, BroadcastStatus.Final::class to GameScore(home = "71", away = "64", state = ScoreState.Final)),
            Triple(pregame to game, false, BroadcastStatus.Pregame::class to null),
            Triple(pregame to inPlay, false, BroadcastStatus.OnAir::class to GameScore(home = "30", away = "28", state = asOf)),
            Triple(pregame to over, false, BroadcastStatus.Final::class to GameScore(home = "71", away = "64", state = ScoreState.Final)),
            // On air by Varsity Network's clock: the feed decides too, but a game not started is believed only from a current feed.
            Triple(onAir to game, true, BroadcastStatus.Pregame::class to null),
            Triple(onAir to inPlay, true, BroadcastStatus.OnAir::class to GameScore(home = "30", away = "28", state = live)),
            Triple(onAir to over, true, BroadcastStatus.Final::class to GameScore(home = "71", away = "64", state = ScoreState.Final)),
            Triple(onAir to game, false, BroadcastStatus.OnAir::class to null),
            Triple(onAir to inPlay, false, BroadcastStatus.OnAir::class to GameScore(home = "30", away = "28", state = asOf)),
            Triple(onAir to over, false, BroadcastStatus.Final::class to GameScore(home = "71", away = "64", state = ScoreState.Final)),
            // Varsity Network's result posted: its own final, whatever the feed says.
            Triple(final to game, true, BroadcastStatus.Final::class to null),
            Triple(final to inPlay, true, BroadcastStatus.Final::class to null),
            Triple(final to over, true, BroadcastStatus.Final::class to null),
            Triple(final to over, false, BroadcastStatus.Final::class to null),
            // A replay never changes.
            Triple(replay to inPlay, true, BroadcastStatus.Replay::class to null),
            Triple(replay to over, true, BroadcastStatus.Replay::class to null),
        )

        for ((cell, current, expected) in table) {
            val (row, event) = cell
            val shown = row(if (current) current(event) else stale(event))
            val name = "${row(Board()).status::class.simpleName} by ${event.phase}${if (current) "" else ", stale"}"
            assertEquals(name, expected, shown.status::class to shown.gameScore)
        }
    }

    @Test
    fun `a broadcast on air whose game the feed has not started shows its start again, as before tip-off`() {
        val onAir = Instant.parse("2026-12-12T19:31:00Z")

        assertEquals(BroadcastStatus.Pregame(Instant.parse("2026-12-12T19:30:00Z"), endsAt = Instant.parse("2026-12-13T00:00:00Z")), okState(onAir, board = current(game)).status)
        // Over or in play, it keeps the end Varsity Network gave it.
        assertEquals(BroadcastStatus.Final(endsAt = Instant.parse("2026-12-13T00:00:00Z")), okState(onAir, board = current(over)).status)
    }

    @Test
    fun `with both finals present and different, Varsity Network's shows and the feed's does not`() {
        for (board in listOf(current(over), stale(over))) {
            val shown = okState(Instant.parse("2026-12-12T21:30:00Z"), result = GameResult(teamScore = "70", opponentScore = "66", status = "W"), board = board)
            assertNull(shown.gameScore)
            assertEquals("70" to "66", shown.home.score to shown.away?.score)
        }
    }

    @Test
    fun `a final the feed gave stays once its topic is no longer current, never as of`() {
        assertEquals(GameScore(home = "71", away = "64", state = ScoreState.Final), okState(Instant.parse("2026-12-12T19:31:00Z"), board = stale(over)).gameScore)
    }

    @Test
    fun `a game the feed does not hold, a topic with nothing held or refused, and no board leave the row as Varsity Network has it`() {
        val onAir = Instant.parse("2026-12-12T19:31:00Z")
        // Princeton v LIU at 18:00Z, on air, and not on this board.
        val princeton = { board: Board -> liveList().rowsAt(onAir, board = board).single { row -> row.id == "princeton:allaccess-Live-271" } }
        assertTrue(princeton(Board()).status is BroadcastStatus.OnAir)

        assertEquals(princeton(Board()), princeton(current(inPlay)))
        for (board in listOf(Board(mapOf(MENS to TopicState.Waiting)), Board(mapOf(MENS to TopicState.Missing("rc 404"))))) {
            assertEquals(okState(onAir), okState(onAir, board = board))
        }
    }

    @Test
    fun `a broadcast with no key, a show or a game with no clock time, is left as it is`() {
        val onAir = Instant.parse("2026-12-12T19:31:00Z")
        val noKey = okStateFacts().copy(feedKey = null)

        assertEquals(present(noKey, onAir, TimeZone.currentSystemDefault(), Board(), scoresOn = true), present(noKey, onAir, TimeZone.currentSystemDefault(), current(inPlay), scoresOn = true))
    }

    @Test
    fun `with scores off a row shows neither source's score and Varsity Network's status, whatever the board holds`() {
        val onAir = { board: Board -> okState(Instant.parse("2026-12-12T19:31:00Z"), board = board, scoresOn = false) }
        val final = { board: Board -> okState(Instant.parse("2026-12-12T21:30:00Z"), result = GameResult(teamScore = "70", opponentScore = "66", status = "W"), board = board, scoresOn = false) }

        for (board in listOf(Board(), current(inPlay), current(over), stale(inPlay))) {
            assertEquals(okState(Instant.parse("2026-12-12T19:31:00Z")).withoutScores(), onAir(board))
            assertEquals(okState(Instant.parse("2026-12-12T21:30:00Z"), result = GameResult(teamScore = "70", opponentScore = "66", status = "W")).withoutScores(), final(board))
        }
        assertNull(onAir(current(over)).gameScore)
        assertTrue(onAir(current(over)).status is BroadcastStatus.OnAir)
    }

    @Test
    fun `a row's crews broadcast the same game, so the table decides theirs too, one not open staying so`() {
        // At 18:45Z Oklahoma's crew has not opened; at 19:31Z both are on air.
        val early = { board: Board -> okState(Instant.parse("2026-12-12T18:45:00Z"), board = board) }
        val late = { board: Board -> okState(Instant.parse("2026-12-12T19:31:00Z"), board = board) }
        assertTrue(early(Board()).crews.single().status is BroadcastStatus.StartsAt)

        assertTrue(early(current(inPlay)).crews.single().status is BroadcastStatus.StartsAt)
        assertTrue(late(current(inPlay)).crews.single().status is BroadcastStatus.OnAir)
        assertTrue(late(current(over)).crews.single().status is BroadcastStatus.Final)
        assertTrue(late(current(game)).crews.single().status is BroadcastStatus.Pregame)
    }

    @Test
    fun `a row whose status the feed changes lands in the section the lists use for that status`() {
        val zone = TimeZone.of("America/Chicago")
        val pregame = { board: Board -> okState(Instant.parse("2026-12-12T18:45:00Z"), board = board) }
        val onAir = { board: Board -> okState(Instant.parse("2026-12-12T19:31:00Z"), board = board) }

        assertEquals(listOf(pregame(Board())), listOf(pregame(Board())).byStatus(zone).later)
        assertEquals(listOf(OK_STATE), listOf(pregame(current(inPlay))).byStatus(zone).onAir.map(Matchup::id))
        assertEquals(listOf(OK_STATE), listOf(onAir(current(over))).byStatus(zone).finished.map(Matchup::id))
        assertEquals(listOf(OK_STATE), listOf(onAir(current(game))).byStatus(zone).later.map(Matchup::id))
        assertEquals(listOf(OK_STATE), listOf(onAir(stale(game))).byStatus(zone).onAir.map(Matchup::id))
    }

    @Test
    fun `a row on air takes its game's score and short detail while the game is in play, and follows the feed`() {
        // Milwaukee v UIC, Milwaukee's broadcast.
        val milwaukee = row(MILWAUKEE)
        assertTrue(milwaukee.status is BroadcastStatus.OnAir)

        assertEquals(GameScore(home = "20", away = "17", ScoreState.Current(detail = "9:26 - 1st")), row(MILWAUKEE, atCheckpoint).gameScore)
        assertEquals(GameScore(home = "25", away = "17", ScoreState.Current(detail = "7:43 - 1st")), row(MILWAUKEE, atMarker).gameScore)
        // Varsity Network's own result stays as it was: none yet.
        assertEquals(milwaukee.home, row(MILWAUKEE, atMarker).home)
    }

    @Test
    fun `a stale topic's score in play is shown as of when it was last current, with no clock, and is live again once current`() {
        val heard = Instant.parse("2026-12-12T20:25:46.001Z")
        val stale = Board(mapOf(MENS to TopicState.Stale(LastSeen(eventsOf(scoreboardEndCheckpoint()), at = heard))))

        assertEquals(GameScore(home = "25", away = "17", ScoreState.AsOf(heard)), row(MILWAUKEE, stale).gameScore)
        assertEquals(ScoreState.Current(detail = "7:43 - 1st"), row(MILWAUKEE, atMarker).gameScore?.state)
    }

    @Test
    fun `with scores off a row keeps its key and drops the feed's score`() {
        val scored = row(MILWAUKEE, atMarker)
        assertNotNull(scored.gameScore)

        val quiet = scored.withoutScores()

        assertEquals(scored.feedKey, quiet.feedKey)
        assertNull(quiet.gameScore)
    }

    @Test
    fun `the evening's games are in the scoreboard topic, both crews of one game on the same event`() {
        val scoreboard = eventsOf(scoreboardEndCheckpoint())
        // Mississippi State v Marquette at 23:30Z and Western Kentucky v UAB at 00:00Z, each with both crews, and
        // Murray State v Santa Clara, which Varsity Network starts at 05:00Z and ESPN at 04:59Z.
        val evening = listOf(
            "msstate:allaccess-Live-8011",
            "marquette:allaccess-Live-451",
            "wku:allaccess-Live-3765",
            "uabirm:allaccess-Live-4818",
            "murraystate:allaccess-Live-47",
        ).map { id -> checkNotNull(row(id).feedKey) }

        val matched = evening.map { key -> key.matchIn(scoreboard) }

        assertEquals(
            listOf("401906797", "401906797", "401919025", "401919025", "401917570").map { id -> "s:40~l:41~e:$id" },
            matched.map { match -> match?.event?.uid },
        )
        // Each crew's own school on its home side.
        assertEquals(listOf("Mississippi State", "Marquette", "Western Kentucky", "UAB", "Murray State"), matched.map { match -> match?.home?.location })
    }

    @Test
    fun `the evening's crews take their game's score in play from the scoreboard topic, each from its own side`() {
        val scoreboard = Board(mapOf(MENS to TopicState.Current(eventsOf(scoreboardEveningCheckpoint()))))
        val crews = listOf("msstate:allaccess-Live-8011", "marquette:allaccess-Live-451", "saintlouisu:allaccess-Live-451")
            .map { id -> scoreboardEveningLiveList().rowsAt(Instant.parse("2026-12-12T23:46:56Z"), board = scoreboard).single { row -> row.id == id } }

        assertEquals(
            listOf(
                // Mississippi State at Marquette, from each crew's side, and Saint Louis v DePaul.
                GameScore(home = "3", away = "0", ScoreState.Current(detail = "19:34 - 1st")),
                GameScore(home = "0", away = "3", ScoreState.Current(detail = "19:34 - 1st")),
                GameScore(home = "12", away = "12", ScoreState.Current(detail = "15:34 - 1st")),
            ),
            crews.map { crew -> crew.gameScore },
        )
    }

    @Test
    fun `a game the feed has over but not completed, called off, is not read as a game, and a completed one is`() {
        val games = eventsOf(calledOffScoreboard())

        assertEquals(listOf(KANSAS_FINAL), games.map(FeedEvent::uid))
        assertEquals(Phase.Post to listOf("65", "61"), games.single().phase to games.single().teams.map(FeedTeam::score))
    }

    @Test
    fun `a broadcast of a game the feed has called off reads as Varsity Network has it, with no score and not Final`() {
        val board = Board(mapOf(MENS to TopicState.Current(eventsOf(calledOffScoreboard()))))
        val canceled = okStateFacts().copy(feedKey = CANCELED_KEY)

        for (at in listOf(Instant.parse("2026-12-12T18:45:00Z"), Instant.parse("2026-12-12T19:31:00Z"))) {
            assertEquals(present(canceled, at, TimeZone.currentSystemDefault(), Board(), scoresOn = true), present(canceled, at, TimeZone.currentSystemDefault(), board, scoresOn = true))
        }
    }

    @Test
    fun `a football broadcast takes its score from the group topic holding its game, the other holding others`() {
        // South Dakota at Tarleton State, on group 81's topic; group 80's holds Army v Navy.
        val board = Board(mapOf(FBS to TopicState.Current(eventsOf(fbs.endCheckpoint())), FCS to TopicState.Current(eventsOf(fcs.endCheckpoint()))))

        assertEquals(GameScore(home = "7", away = "10", ScoreState.Current(detail = "4:03 - 2nd")), southDakota(board).gameScore)
    }

    @Test
    fun `a game on both football topics counts once, as the one current has it, else as the one heard from last`() {
        val earlier = eventsOf(fcs.checkpoint())
        val later = eventsOf(fcs.endCheckpoint())
        val heard = Instant.parse("2026-12-13T01:50:00Z")

        val bothCurrent = Board(mapOf(FBS to TopicState.Current(later), FCS to TopicState.Current(later)))
        val oneCurrent = Board(mapOf(FBS to TopicState.Current(later), FCS to TopicState.Stale(LastSeen(earlier, at = heard))))
        val bothStale = Board(mapOf(FBS to TopicState.Stale(LastSeen(earlier, at = heard)), FCS to TopicState.Stale(LastSeen(later, at = heard.plus(60.seconds)))))

        assertEquals(GameScore(home = "7", away = "10", ScoreState.Current(detail = "4:03 - 2nd")), southDakota(bothCurrent).gameScore)
        assertEquals(GameScore(home = "7", away = "10", ScoreState.Current(detail = "4:03 - 2nd")), southDakota(oneCurrent).gameScore)
        assertEquals(GameScore(home = "7", away = "10", ScoreState.AsOf(heard.plus(60.seconds))), southDakota(bothStale).gameScore)
    }

    // The Live list as fetched at the end of the men's scoreboard recording, shown with [board].
    private fun rows(board: Board = Board()) = scoreboardLiveList().rowsAt(Instant.parse("2026-12-12T20:25:48Z"), board = board)

    private fun row(id: String, board: Board = Board()): Matchup = rows(board).single { it.id == id }

    // South Dakota's broadcast at the end of the group 81 recording, on air, shown with [board].
    private fun southDakota(board: Board) = topicBroadcasts().rowsAt(Instant.parse("2026-12-13T01:58:45Z"), board = board).single { it.id == "usd:allaccess-Live-2092" }

    private fun current(event: FeedEvent) = Board(mapOf(MENS to TopicState.Current(listOf(event))))

    private fun stale(event: FeedEvent) = Board(mapOf(MENS to TopicState.Stale(LastSeen(listOf(event), at = lastHeard))))

    private fun boardOf(snapshot: String): Board = Board(mapOf(MENS to TopicState.Current(eventsOf(snapshot))))
}
