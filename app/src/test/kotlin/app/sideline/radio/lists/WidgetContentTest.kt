package app.sideline.radio.lists

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.facts
import app.sideline.radio.data.rowAt
import app.sideline.radio.data.rowsAt
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedEvent
import app.sideline.radio.data.scores.FeedTeam
import app.sideline.radio.data.scores.GameScore
import app.sideline.radio.data.scores.HeldGame
import app.sideline.radio.data.scores.LastSeen
import app.sideline.radio.data.scores.OK_STATE
import app.sideline.radio.data.scores.Phase
import app.sideline.radio.data.scores.SILENCE
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.liveList
import app.sideline.radio.data.scores.okStateGame
import app.sideline.radio.data.scores.topicsOf
import app.sideline.radio.data.withoutScores
import app.sideline.radio.rules.ShownAs
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }
private val MENS = topicsOf("mbball").single()
private val inPlay = okStateGame().copy(phase = Phase.In, shortDetail = "2:10 - 2nd", teams = listOf(FeedTeam(id = "197", location = "Oklahoma State", shortDisplayName = "Oklahoma St", abbreviation = "OKST", score = "60"), FeedTeam(id = "201", location = "Oklahoma", shortDisplayName = "Oklahoma", abbreviation = "OU", score = "58")))

class WidgetContentTest {

    private val items: List<ContentItem> =
        JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-two.json")).readText())
    private val liberty = items[0] // opens 2026-12-04T21:30Z, game at 23:00Z, ends 2026-12-05T06:00Z, source oas-2308
    private val iowa = items[1] // 2026-12-04T22:45Z to 2026-12-05T04:45Z, no game start, source oas-2055

    // Iowa is on air; Liberty is in its pregame, still to come.
    private val now = Instant.parse("2026-12-04T22:50:00Z")

    // Saved at 06:22Z on 2026-12-05, listed here in the API's order, by opening.
    private val finals: List<ContentItem> =
        JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-final.json")).readText())
    private val gonzaga = finals[0] // opens 01:30Z, final (W 87 to 45), ends 06:30Z, source oas-1503
    private val northDakotaState = finals[1] // opens 01:00Z, on air with no result, source oas-832
    private val arkansas = finals[2] // opens 20:30Z, source oas-2049
    private val savedAt = Instant.parse("2026-12-05T06:22:19Z")
    private val listed = listOf(northDakotaState, gonzaga, arkansas)

    // From the same answer: Minnesota's volleyball game on 2026-12-05, its time "tbd", and its hockey game that evening.
    private val tbd: List<ContentItem> =
        JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-tbd.json")).readText())
    private val volleyball = tbd[0] // opens 2026-12-06T00:00Z, ends 03:00Z, listed first by the API
    private val hockey = tbd[1] // opens 2026-12-06T00:40Z, game at 01:00Z (7:00 pm on the 5th in Chicago), ends 04:10Z
    private val afternoon = Instant.parse("2026-12-05T20:00:00Z")
    private val volleyballOpens = Instant.parse("2026-12-06T00:00:00Z")
    private val chicago = TimeZone.of("America/Chicago")

    // Saved 2026-12-05, in the API's order: Georgia Southern's final, Rhode Island v Providence
    // (linked, at Rhode Island, on air from 17:00), Oklahoma v Michigan at a neutral site (three
    // linked: Oklahoma opens 18:30, Michigan and Oklahoma's Spanish call 18:45, the game is at 19:00),
    // and Bradley's women's basketball, opening 19:20.
    private val linked: List<ContentItem> =
        JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-linked.json")).readText())
    private val beforeMichiganOpens = Instant.parse("2026-12-05T18:40:00Z")

    @Test
    fun `on air comes before later`() {
        assertEquals(listOf(iowa.contentUid, liberty.contentUid), ids(widgetContent(listOf(liberty, iowa).facts(), savedOn = SavedOn.Today, ShownAs(emptySet(), scores = true, Board()), now, chicago)))
    }

    @Test
    fun `the listener's teams come first, even when the rest are on air`() {
        assertEquals(listOf(liberty.contentUid, iowa.contentUid), ids(widgetContent(listOf(iowa, liberty).facts(), savedOn = SavedOn.Today, ShownAs(setOf("oas-2308"), scores = true, Board()), now, chicago)))
    }

    @Test
    fun `among the listener's teams, on air comes before later`() {
        val content = widgetContent(listOf(liberty, iowa).facts(), savedOn = SavedOn.Today, ShownAs(setOf("oas-2055", "oas-2308"), scores = true, Board()), now, chicago)

        assertEquals(listOf(iowa.contentUid, liberty.contentUid), ids(content))
    }

    @Test
    fun `later rows, pregame among them, are in the order of the start each shows`() {
        // At 22:00 the saved order, by opening, is one on air since 21:00, Liberty (game at 23:00), Iowa (22:45), then one at 23:30.
        val onAir = iowa.copy(contentUid = "on-air", publishDate = Instant.parse("2026-12-04T21:00:00Z"))
        val second = iowa.copy(contentUid = "second", publishDate = Instant.parse("2026-12-04T23:30:00Z"))

        val content = widgetContent(listOf(onAir, liberty, iowa, second).facts(), savedOn = SavedOn.Today, ShownAs(emptySet(), scores = true, Board()), Instant.parse("2026-12-04T22:00:00Z"), chicago)

        assertEquals(listOf("on-air", iowa.contentUid, liberty.contentUid, "second"), ids(content))
    }

    @Test
    fun `nothing saved, nothing on today and an out of date schedule are told apart`() {
        assertEquals(WidgetContent.NothingSaved, widgetContent(saved = null, savedOn = SavedOn.Never, ShownAs(emptySet(), scores = true, Board()), now, chicago))
        assertEquals(WidgetContent.NothingOn, widgetContent(saved = emptyList(), savedOn = SavedOn.Today, ShownAs(emptySet(), scores = true, Board()), now, chicago))
        // A broadcast no longer live is a replay, which the widget does not list.
        assertEquals(WidgetContent.NothingOn, widgetContent(listOf(liberty.copy(isLive = false)).facts(), savedOn = SavedOn.Today, ShownAs(emptySet(), scores = true, Board()), now, chicago))
        // Saved this morning, more than 12 hours ago: ContentApi no longer reads it back.
        assertEquals(WidgetContent.OutOfDate, widgetContent(saved = null, savedOn = SavedOn.Today, ShownAs(emptySet(), scores = true, Board()), now, chicago))
    }

    @Test
    fun `an earlier day's schedule with nothing left is not taken for today's`() {
        assertEquals(WidgetContent.OutOfDate, widgetContent(saved = emptyList(), savedOn = SavedOn.EarlierDay, ShownAs(emptySet(), scores = true, Board()), now, chicago))
        assertEquals(WidgetContent.OutOfDate, widgetContent(saved = null, savedOn = SavedOn.EarlierDay, ShownAs(emptySet(), scores = true, Board()), now, chicago))
        // What it still has on air is on air today all the same.
        assertEquals(listOf(iowa.contentUid), ids(widgetContent(listOf(iowa).facts(), savedOn = SavedOn.EarlierDay, ShownAs(emptySet(), scores = true, Board()), now, chicago)))
    }

    @Test
    fun `the widget is redrawn when the next listed broadcast starts, the listener's teams or not`() {
        // At 22:00 Liberty is in its pregame until 23:00; Iowa, not starred and listed last, starts at 22:45.
        val at = Instant.parse("2026-12-04T22:00:00Z")
        val content = widgetContent(listOf(liberty, iowa).facts(), savedOn = SavedOn.Today, ShownAs(setOf("oas-2308"), scores = true, Board()), at, chicago)

        assertEquals(Instant.parse("2026-12-04T22:45:00Z"), nextRedraw(content, at))
    }

    @Test
    fun `a finished game comes after everything on air or still to come`() {
        val content = widgetContent(listed.facts(), savedOn = SavedOn.Today, ShownAs(emptySet(), scores = true, Board()), savedAt, chicago)

        assertEquals(listOf(northDakotaState.contentUid, arkansas.contentUid, gonzaga.contentUid), ids(content))
    }

    @Test
    fun `a starred team's finished game gives way to other games still on air or to come`() {
        assertEquals(
            listOf(northDakotaState.contentUid, arkansas.contentUid, gonzaga.contentUid),
            ids(widgetContent(listed.facts(), savedOn = SavedOn.Today, ShownAs(setOf("oas-1503"), scores = true, Board()), savedAt, chicago)),
        )
        // The listener's teams' games still to come keep their place first.
        assertEquals(
            listOf(arkansas.contentUid, northDakotaState.contentUid, gonzaga.contentUid),
            ids(widgetContent(listed.facts(), savedOn = SavedOn.Today, ShownAs(setOf("oas-1503", "oas-2049"), scores = true, Board()), savedAt, chicago)),
        )
    }

    @Test
    fun `with only a finished game left, the widget lists it and is redrawn at its end`() {
        val content = widgetContent(listOf(gonzaga).facts(), savedOn = SavedOn.Today, ShownAs(emptySet(), scores = true, Board()), savedAt, chicago)

        assertEquals(listOf(gonzaga.contentUid), ids(content))
        assertEquals(Instant.parse("2026-12-05T06:30:00Z"), nextRedraw(content, savedAt))
    }

    @Test
    fun `a game whose time is to be decided comes after the timed games of its day, open or not`() {
        for (now in listOf(afternoon, volleyballOpens)) {
            assertEquals(listOf(hockey.contentUid, volleyball.contentUid), ids(widgetContent(tbd.facts(), savedOn = SavedOn.Today, ShownAs(emptySet(), scores = true, Board()), now, chicago)))
        }
    }

    @Test
    fun `an all day game comes after the timed games of its day`() {
        // Oklahoma State's all day wrestling opens 2026-12-06T09:00Z and ends 10:00Z; its basketball opens 20:30Z.
        val allDay: List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-upcoming-all-day.json")).readText())
        val content = widgetContent(allDay.facts(), savedOn = SavedOn.Today, ShownAs(emptySet(), scores = true, Board()), Instant.parse("2026-12-06T06:00:00Z"), chicago)

        assertEquals(listOf(allDay[1].contentUid, allDay[0].contentUid), ids(content))
    }

    @Test
    fun `with no rows, no redraw`() {
        assertEquals(null, nextRedraw(widgetContent(saved = emptyList(), savedOn = SavedOn.Today, ShownAs(emptySet(), scores = true, Board()), now, chicago), now))
        assertEquals(null, nextRedraw(widgetContent(saved = null, savedOn = SavedOn.Never, ShownAs(emptySet(), scores = true, Board()), now, chicago), now))
    }

    @Test
    fun `linked broadcasts are one row, as Live lists them`() {
        assertEquals(
            listOf(linked[1], linked[3], linked[6], linked[0]).map { it.contentUid },
            ids(widgetContent(linked.facts(), savedOn = SavedOn.Today, ShownAs(emptySet(), scores = true, Board()), beforeMichiganOpens, chicago)),
        )
        // A starred school's crew stands for its game, which goes first with the listener's teams.
        assertEquals(
            listOf(linked[4], linked[1], linked[6], linked[0]).map { it.contentUid },
            ids(widgetContent(linked.facts(), savedOn = SavedOn.Today, ShownAs(setOf("oas-1344"), scores = true, Board()), beforeMichiganOpens, chicago)),
        )
    }

    @Test
    fun `a row offers play only once its broadcast has opened, and only with a stream`() {
        // Michigan's crew opens at 18:45 and Bradley at 19:20; Rhode Island is on air, Georgia Southern's game final.
        val starredMichigan = rows(widgetContent(linked.facts(), savedOn = SavedOn.Today, ShownAs(setOf("oas-1344"), scores = true, Board()), beforeMichiganOpens, chicago))
        assertEquals(listOf(false, true, false, true), starredMichigan.map { it.canPlayAt(beforeMichiganOpens) })
        // Liberty in its pregame.
        assertTrue(liberty.rowAt(now).canPlayAt(now))

        val michiganOpens = Instant.parse("2026-12-05T18:45:00Z")
        assertTrue(rows(widgetContent(linked.facts(), savedOn = SavedOn.Today, ShownAs(setOf("oas-1344"), scores = true, Board()), michiganOpens, chicago)).first().canPlayAt(michiganOpens))

        assertFalse(iowa.copy(playbackFormats = emptyMap()).rowAt(now).canPlayAt(now))
        // A game whose time is to be decided, before its opening and after.
        assertFalse(volleyball.rowAt(afternoon, chicago).canPlayAt(afternoon))
        assertTrue(volleyball.rowAt(volleyballOpens, chicago).canPlayAt(volleyballOpens))
    }

    @Test
    fun `a game the live scores have over goes with the finished games, and with scores off the rows are as with no board`() {
        // Five broadcasts on air at 19:45Z on 2026-12-12; Oklahoma State v Oklahoma, both crews one row, over by the feed.
        val at = Instant.parse("2026-12-12T19:45:00Z")
        val over = Board(mapOf(MENS to TopicState.Current(listOf(okStateGame().copy(phase = Phase.Post, shortDetail = "Final", teams = listOf(FeedTeam(id = "197", location = "Oklahoma State", shortDisplayName = "Oklahoma St", abbreviation = "OKST", score = "71"), FeedTeam(id = "201", location = "Oklahoma", shortDisplayName = "Oklahoma", abbreviation = "OU", score = "64")))))))
        fun rows(shownAs: ShownAs) = (widgetContent(liveList().facts(), SavedOn.Today, shownAs, at, chicago) as WidgetContent.Rows).rows

        val decided = rows(ShownAs(emptySet(), scores = true, over))
        val noBoard = rows(ShownAs(emptySet(), scores = true, Board()))

        assertTrue(noBoard.all { it.status is BroadcastStatus.OnAir })
        assertTrue(decided.last().status is BroadcastStatus.Final)
        assertEquals(noBoard.map { it.id }.toSet(), decided.map { it.id }.toSet())
        assertEquals(noBoard.map { it.withoutScores() }, rows(ShownAs(emptySet(), scores = false, over)))
    }

    @Test
    fun `a broadcast on air whose game the feed has not started is redrawn at the next moment still to come, not at its start gone by`() {
        val at = Instant.parse("2026-12-12T19:45:00Z")
        val notStarted = Board(mapOf(MENS to TopicState.Current(listOf(okStateGame()))))

        val content = widgetContent(liveList().facts(), SavedOn.Today, ShownAs(emptySet(), scores = true, notStarted), at, chicago)

        // Its start, 19:30Z, has gone by; Florida's broadcast ends at 21:30Z.
        assertTrue((content as WidgetContent.Rows).rows.any { it.status is BroadcastStatus.Pregame })
        assertEquals(Instant.parse("2026-12-12T21:30:00Z"), nextRedraw(content, at))
    }

    @Test
    fun `a game in play shows the feed's score and clock, is redrawn SILENCE after each draw, and shows no score with scores off`() {
        val at = Instant.parse("2026-12-12T19:45:00Z")
        val drawnAt = at.plus(90.seconds)
        val playing = Board(mapOf(MENS to TopicState.Current(listOf(inPlay))))

        val content = widgetContent(liveList().facts(), SavedOn.Today, ShownAs(emptySet(), scores = true, playing), at, chicago)
        val okState = rows(content).single { it.id == OK_STATE }

        assertEquals(GameScore(home = "60", away = "58", state = ScoreState.Current("2:10 - 2nd")), okState.gameScore)
        assertEquals(drawnAt + SILENCE, drawnAgainAt(content, madeAt = at, drawnAt = drawnAt))
        assertTrue(rows(widgetContent(liveList().facts(), SavedOn.Today, ShownAs(emptySet(), scores = false, playing), at, chicago)).all { it.gameScore == null })
    }

    @Test
    fun `a held score is redrawn SILENCE after each draw, as a current one is, so a process killed since does not leave it drawn`() {
        val at = Instant.parse("2026-12-12T19:45:00Z")
        val drawnAt = at.plus(90.seconds)
        val board = Board(mapOf(MENS to TopicState.Current(listOf(inPlay))))

        val content = widgetContent(liveList().facts(), SavedOn.Today, ShownAs(emptySet(), scores = true, board, hold = HeldGame("mbball", inPlay)), at, chicago)

        assertEquals(ScoreState.Held("2:10 - 2nd"), rows(content).single { it.id == OK_STATE }.gameScore?.state)
        assertEquals(drawnAt + SILENCE, drawnAgainAt(content, madeAt = at, drawnAt = drawnAt))
    }

    @Test
    fun `a score only as of a past moment, and no score, are redrawn only when a row next reads otherwise`() {
        val at = Instant.parse("2026-12-12T19:45:00Z")
        val asOf = Board(mapOf(MENS to TopicState.Stale(LastSeen(listOf(inPlay), at = at.minus(60.seconds)))))

        val stale = widgetContent(liveList().facts(), SavedOn.Today, ShownAs(emptySet(), scores = true, asOf), at, chicago)
        val none = widgetContent(liveList().facts(), SavedOn.Today, ShownAs(emptySet(), scores = true, Board()), at, chicago)

        assertEquals(ScoreState.AsOf(at.minus(60.seconds)), rows(stale).single { it.id == OK_STATE }.gameScore?.state)
        assertEquals(nextRedraw(stale, at), drawnAgainAt(stale, madeAt = at, drawnAt = at))
        assertEquals(nextRedraw(none, at), drawnAgainAt(none, madeAt = at, drawnAt = at))
    }

    @Test
    fun `a change of the live scores redraws the widget only when a row it shows reads otherwise`() {
        val at = Instant.parse("2026-12-12T19:45:00Z")
        fun content(vararg games: FeedEvent) = widgetContent(liveList().facts(), SavedOn.Today, ShownAs(emptySet(), scores = true, Board(mapOf(MENS to TopicState.Current(games.toList())))), at, chicago)
        val drawn = content(inPlay)
        val okState = rows(drawn).indexOfFirst { it.id == OK_STATE }

        // Its clock ran on.
        val clock = content(inPlay.copy(shortDetail = "1:58 - 2nd"))
        assertTrue(redraws(drawn, clock, rowCount = okState + 1))
        assertFalse(redraws(drawn, clock, rowCount = okState))

        // Another game of the topic, in no row.
        val other = inPlay.copy(uid = "s:40~l:41~e:401", teams = listOf(FeedTeam(id = "2", location = "Auburn", shortDisplayName = "Auburn", abbreviation = "AUB", score = "41"), FeedTeam(id = "333", location = "Alabama", shortDisplayName = "Alabama", abbreviation = "ALA", score = "39")))
        assertFalse(redraws(drawn, content(inPlay, other), rowCount = rows(drawn).size))
        assertFalse(redraws(drawn, content(inPlay, other.copy(shortDetail = "0:40 - 2nd")), rowCount = rows(drawn).size))
    }

    @Test
    fun `the row marked as playing is the one of the broadcast playing or of a crew linked to it, among the rows shown`() {
        val content = widgetContent(linked.facts(), savedOn = SavedOn.Today, ShownAs(emptySet(), scores = true, Board()), beforeMichiganOpens, chicago)
        val shown = rows(content).size
        // Michigan's crew is linked to the second row's game, which another broadcast stands for.
        assertEquals(linked[3].contentUid, rows(content)[1].id)
        assertEquals(listOf(1), playingRows(content, linked[4].contentUid, rowCount = shown))
        assertEquals(listOf(1), playingRows(content, linked[3].contentUid, rowCount = shown))

        // Below the rows shown, in no row, or nothing playing.
        assertEquals(emptyList<Int>(), playingRows(content, linked[4].contentUid, rowCount = 1))
        assertEquals(emptyList<Int>(), playingRows(content, "an-episode", rowCount = shown))
        assertEquals(emptyList<Int>(), playingRows(content, null, rowCount = shown))
        assertEquals(emptyList<Int>(), playingRows(WidgetContent.NothingOn, linked[4].contentUid, rowCount = shown))
    }

    @Test
    fun `a process started again draws the games the widget drew last as of, until the board has their topic`() {
        val at = Instant.parse("2026-12-12T19:45:00Z")
        val playing = Board(mapOf(MENS to TopicState.Current(listOf(inPlay))))
        val drawn = rows(widgetContent(liveList().facts(), SavedOn.Today, ShownAs(emptySet(), scores = true, playing), at, chicago))

        val kept = playing.keptFor(drawn, at)
        val later = at.plus(300.seconds)
        val restarted = rows(widgetContent(liveList().facts(), SavedOn.Today, ShownAs(emptySet(), scores = true, Board().orKept(kept)), later, chicago))
        val current = rows(widgetContent(liveList().facts(), SavedOn.Today, ShownAs(emptySet(), scores = true, playing.orKept(kept)), later, chicago))

        // One game, without its clock.
        assertEquals(mapOf(MENS to LastSeen(listOf(inPlay.copy(shortDetail = "")), at)), kept)
        assertEquals(GameScore(home = "60", away = "58", state = ScoreState.AsOf(at)), restarted.single { it.id == OK_STATE }.gameScore)
        assertTrue(restarted.single { it.id == OK_STATE }.status is BroadcastStatus.OnAir)
        assertEquals(ScoreState.Current("2:10 - 2nd"), current.single { it.id == OK_STATE }.gameScore?.state)
    }

    @Test
    fun `the game-time service is set to start at the next start of a starred team's game the widget lists`() {
        val before = Instant.parse("2026-12-12T19:00:00Z")
        val rows = liveList().rowsAt(before, chicago)
        val okStateTeam = rows.single { it.id == OK_STATE }.sourceUids.toSet()

        assertEquals(Instant.parse("2026-12-12T19:30:00Z"), rows.nextGameTime(okStateTeam, before))
        assertEquals(null, rows.nextGameTime(okStateTeam, Instant.parse("2026-12-12T19:30:00Z")))
        assertEquals(null, rows.nextGameTime(emptySet(), before))
    }

    private fun ids(content: WidgetContent): List<String> = when (content) {
        WidgetContent.NothingSaved, WidgetContent.OutOfDate, WidgetContent.NothingOn -> emptyList()
        is WidgetContent.Rows -> content.rows.map { it.id }
    }

    private fun rows(content: WidgetContent): List<Matchup> = when (content) {
        WidgetContent.NothingSaved, WidgetContent.OutOfDate, WidgetContent.NothingOn -> emptyList()
        is WidgetContent.Rows -> content.rows
    }
}
