package app.sideline.radio.data

import app.sideline.radio.data.BroadcastStatus.Untimed.Kind.AllDay
import app.sideline.radio.data.BroadcastStatus.Untimed.Kind.TimeTbd
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.DateInfo
import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.GameScore
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.rules.playingScore
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

class MatchupTest {

    private val items: List<ContentItem> =
        JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-two.json")).readText())
    private val liberty = items[0] // opens 2026-12-04T21:30Z, game at 23:00Z, Liberty 17, Jacksonville State 20
    private val iowa = items[1] // starts 2026-12-04T22:45Z, no game object
    private val replay: ContentItem = // Tennessee 74, Virginia Tech 75; game started 2026-12-04T02:00Z
        JSON.decodeFromString<List<ContentItem>>(checkNotNull(javaClass.getResource("/content-replays-two.json")).readText())[0]

    private val gaps: List<ContentItem> =
        JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-pregame.json")).readText())
    private val drexel = gaps[0] // Drexel v La Salle: opens 2026-12-05T14:00Z, game at 19:00Z, ends 23:00Z
    private val bowlingGreen = gaps[1] // opens 2026-12-05T08:00Z, game time "tbd": startDateTime null

    private val opens = Instant.parse("2026-12-05T14:00:00Z")
    private val game = Instant.parse("2026-12-05T19:00:00Z")
    private val ends = Instant.parse("2026-12-05T23:00:00Z")

    // Saved at 06:22Z on 2026-12-05.
    private val finals: List<ContentItem> =
        JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-final.json")).readText())
    private val gonzaga = finals[0] // Gonzaga 87, Yale 45 (W): opens 01:30Z, game at 02:00Z, ends 06:30Z
    private val northDakotaState = finals[1] // v New Mexico: game at 02:10Z, ends 18:00Z, no result yet
    private val arkansas = finals[2] // opens 20:30Z, no game object
    private val savedAt = Instant.parse("2026-12-05T06:22:19Z")
    private val gonzagaOpens = Instant.parse("2026-12-05T01:30:00Z")
    private val gonzagaGame = Instant.parse("2026-12-05T02:00:00Z")
    private val gonzagaEnds = Instant.parse("2026-12-05T06:30:00Z")
    private val gonzagaResult = checkNotNull(gonzaga.game?.result)

    // From the same answer: Minnesota's volleyball game on 2026-12-05, its time "tbd", and its hockey game that evening.
    private val tbd: List<ContentItem> =
        JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-tbd.json")).readText())
    private val volleyball = tbd[0] // startDateTime null; opens 2026-12-06T00:00Z, ends 03:00Z
    private val hockey = tbd[1] // opens 2026-12-06T00:40Z, game at 01:00Z (7:00 pm on the 5th in Chicago), ends 04:10Z
    private val volleyballOpens = Instant.parse("2026-12-06T00:00:00Z")
    private val volleyballEnds = Instant.parse("2026-12-06T03:00:00Z")
    private val afternoon = Instant.parse("2026-12-05T20:00:00Z")

    // From the upcoming answer saved 2026-12-06T03:33Z: Oklahoma State's wrestling "Cougar Clash" on the 6th,
    // "allDay", and its basketball game at South Carolina that afternoon.
    private val allDayItems: List<ContentItem> =
        JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-upcoming-all-day.json")).readText())
    private val wrestling = allDayItems[0] // startDateTime null, tbd false; opens 2026-12-06T09:00Z, ends 10:00Z
    private val basketball = allDayItems[1] // opens 2026-12-06T20:30Z, game at 21:00Z (3:00 pm in Chicago)
    private val night = Instant.parse("2026-12-06T06:00:00Z") // Midnight in Chicago

    @Test
    fun `a result reported before the scheduled end makes the game final`() {
        assertEquals(BroadcastStatus.Final(gonzagaEnds), liveStatus(opens = gonzagaOpens, gameStart = gonzagaGame, endsAt = gonzagaEnds, now = savedAt, gameOver = gonzagaResult.isOver()))

        val row = gonzaga.rowAt(savedAt)
        assertEquals(BroadcastStatus.Final(gonzagaEnds), row.status)
        assertEquals("87", row.home.score)
        assertEquals("45", row.away?.score)
    }

    @Test
    fun `a result counts from the game's start only, as a score does`() {
        assertEquals(BroadcastStatus.StartsAt(time = gonzagaGame, opens = gonzagaOpens, endsAt = gonzagaEnds), liveStatus(opens = gonzagaOpens, gameStart = gonzagaGame, endsAt = gonzagaEnds, now = Instant.parse("2026-12-05T01:00:00Z"), gameOver = gonzagaResult.isOver()))
        assertEquals(BroadcastStatus.Pregame(time = gonzagaGame, endsAt = gonzagaEnds), liveStatus(opens = gonzagaOpens, gameStart = gonzagaGame, endsAt = gonzagaEnds, now = gonzagaOpens, gameOver = gonzagaResult.isOver()))
        assertEquals(BroadcastStatus.Final(gonzagaEnds), liveStatus(opens = gonzagaOpens, gameStart = gonzagaGame, endsAt = gonzagaEnds, now = gonzagaGame, gameOver = gonzagaResult.isOver()))
    }

    @Test
    fun `a final game stays final with scores switched off, with no score and no hint of the winner`() {
        val row = gonzaga.rowAt(savedAt).withoutScores()

        assertEquals(BroadcastStatus.Final(gonzagaEnds), row.status)
        assertNull(row.home.score)
        assertNull(row.away?.score)
        // Neither side is dimmed as the trailing one.
        assertTrue(isShownAtFullStrength(side = row.home, other = row.away))
        assertTrue(isShownAtFullStrength(side = checkNotNull(row.away), other = row.home))
    }

    @Test
    fun `a game with no result stays on air`() {
        val row = northDakotaState.rowAt(savedAt)

        assertEquals(BroadcastStatus.OnAir(Instant.parse("2026-12-05T18:00:00Z")), row.status)
        // The API sends an empty result object before a game is over.
        assertEquals(BroadcastStatus.OnAir(ends), liveStatus(opens = opens, gameStart = game, endsAt = ends, now = game, gameOver = northDakotaState.game?.result.isOver()))
    }

    @Test
    fun `a result without both scores and a status does not count`() {
        assertEquals(BroadcastStatus.OnAir(ends), liveStatus(opens = opens, gameStart = game, endsAt = ends, now = game, gameOver = gonzagaResult.copy(teamScore = null).isOver()))
        assertEquals(BroadcastStatus.OnAir(ends), liveStatus(opens = opens, gameStart = game, endsAt = ends, now = game, gameOver = gonzagaResult.copy(status = null).isOver()))
    }

    @Test
    fun `a result on a broadcast with no game start counts once the broadcast opens`() {
        assertEquals(BroadcastStatus.StartsAt(opens, opens, ends), liveStatus(opens, gameStart = null, ends, now = Instant.parse("2026-12-05T13:59:59Z"), gameOver = gonzagaResult.isOver()))
        assertEquals(BroadcastStatus.Final(ends), liveStatus(opens, gameStart = null, ends, now = opens, gameOver = gonzagaResult.isOver()))
    }

    @Test
    fun `a final game plays as live until its end and tells the player its game is over`() {
        val playable = checkNotNull(gonzaga.rowAt(savedAt).playableAt(savedAt))

        assertTrue(playable.isLive)
        assertEquals(gonzagaEnds, playable.endsAt)
        assertNull(playable.startsAt)
        assertTrue(playable.gameOver)
    }

    @Test
    fun `a game on air with no result plays as live until its end, its game not over`() {
        val playable = checkNotNull(northDakotaState.rowAt(savedAt).playableAt(savedAt))

        assertTrue(playable.isLive)
        assertEquals(Instant.parse("2026-12-05T18:00:00Z"), playable.endsAt)
        assertNull(playable.startsAt)
        assertFalse(playable.gameOver)
    }

    @Test
    fun `finished games are set apart from those on air and later`() {
        val split = finals.map { it.rowAt(savedAt) }.byStatus(TimeZone.UTC)

        assertEquals(listOf(northDakotaState.contentUid), split.onAir.map { it.id })
        assertEquals(listOf(arkansas.contentUid), split.later.map { it.id })
        assertEquals(listOf(gonzaga.contentUid), split.finished.map { it.id })
    }

    @Test
    fun `before the broadcast opens, the start is the game's`() {
        assertEquals(BroadcastStatus.StartsAt(game, opens, ends), liveStatus(opens = opens, gameStart = game, endsAt = ends, now = Instant.parse("2026-12-05T13:59:59Z")))
    }

    @Test
    fun `from the opening until the game starts it is pregame`() {
        assertEquals(BroadcastStatus.Pregame(time = game, endsAt = ends), liveStatus(opens = opens, gameStart = game, endsAt = ends, now = opens))
        assertEquals(BroadcastStatus.Pregame(time = game, endsAt = ends), liveStatus(opens = opens, gameStart = game, endsAt = ends, now = Instant.parse("2026-12-05T18:59:59Z")))
    }

    @Test
    fun `from the game's start it is on air`() {
        assertEquals(BroadcastStatus.OnAir(ends), liveStatus(opens = opens, gameStart = game, endsAt = ends, now = game))
    }

    @Test
    fun `with no game start the opening is the start, as it always was`() {
        assertEquals(BroadcastStatus.StartsAt(opens, opens, ends), liveStatus(opens, gameStart = null, ends, now = Instant.parse("2026-12-05T13:59:59Z")))
        assertEquals(BroadcastStatus.OnAir(ends), liveStatus(opens, gameStart = null, ends, now = opens))
    }

    @Test
    fun `a game that starts before its broadcast opens shows its start until the opening and has no pregame`() {
        val early = Instant.parse("2026-12-05T13:30:00Z")

        assertEquals(BroadcastStatus.StartsAt(early, opens, ends), liveStatus(opens = opens, gameStart = early, endsAt = ends, now = Instant.parse("2026-12-05T13:45:00Z")))
        assertEquals(BroadcastStatus.OnAir(ends), liveStatus(opens = opens, gameStart = early, endsAt = ends, now = opens))
        assertEquals(BroadcastStatus.OnAir(ends), liveStatus(opens, gameStart = opens, ends, now = opens))
    }

    @Test
    fun `past its scheduled end a broadcast stays on air, as before, until the listing drops it`() {
        assertEquals(BroadcastStatus.OnAir(ends), liveStatus(opens = opens, gameStart = game, endsAt = ends, now = Instant.parse("2026-12-05T23:30:00Z")))
    }

    @Test
    fun `a real game five hours after its broadcast opens is pregame and playable`() {
        val now = Instant.parse("2026-12-05T15:00:00Z")
        val row = drexel.rowAt(now)

        assertEquals(BroadcastStatus.Pregame(time = game, endsAt = ends), row.status)
        assertEquals("La Salle", row.away?.name)
        val playable = checkNotNull(row.playableAt(now))
        assertTrue(playable.isLive)
        assertEquals(ends, playable.endsAt)
    }

    @Test
    fun `a broadcast played before its game carries the game's start, and one on air carries none`() {
        val pregame = Instant.parse("2026-12-05T15:00:00Z")
        assertEquals(game, checkNotNull(drexel.rowAt(pregame).playableAt(pregame)).startsAt)
        // Listed before it opened and tapped at the opening.
        assertEquals(game, checkNotNull(drexel.rowAt(Instant.parse("2026-12-05T13:00:00Z")).playableAt(opens)).startsAt)
        assertNull(checkNotNull(drexel.rowAt(game).playableAt(game)).startsAt)
        // Nor does one whose time is to be decided: its opening is no start.
        val opening = Instant.parse("2026-12-05T08:00:00Z")
        assertNull(checkNotNull(bowlingGreen.rowAt(Instant.parse("2026-12-05T07:00:00Z")).playableAt(opening)).startsAt)
    }

    @Test
    fun `in its pregame a game shows no score, though the API has one`() {
        // Liberty opens at 21:30 and its game starts at 23:00; the saved item scores it 17 to 20.
        val row = liberty.rowAt(now = Instant.parse("2026-12-04T22:00:00Z"))

        assertTrue(row.status is BroadcastStatus.Pregame)
        assertNull(row.home.score)
        assertNull(row.away?.score)
    }

    @Test
    fun `a row listed before its broadcast opens plays from the opening, not from the game's start`() {
        val row = drexel.rowAt(now = Instant.parse("2026-12-05T13:00:00Z"))

        assertEquals(BroadcastStatus.StartsAt(game, opens, ends), row.status)
        assertNull(row.playableAt(Instant.parse("2026-12-05T13:59:59Z")))
        assertNotNull(row.playableAt(opens))
    }

    @Test
    fun `a game whose time is to be decided is on its date, not at its broadcast's opening, and not on air once open`() {
        val opening = Instant.parse("2026-12-05T08:00:00Z")
        val end = Instant.parse("2026-12-05T08:01:00Z")
        val day = LocalDate(year = 2026, month = 12, day = 5)

        assertEquals(BroadcastStatus.UntimedNotOpen(day = day, kind = TimeTbd, opens = opening, endsAt = end), bowlingGreen.rowAt(now = Instant.parse("2026-12-05T07:00:00Z")).status)
        assertEquals(BroadcastStatus.UntimedOpen(day, TimeTbd, end), bowlingGreen.rowAt(now = opening).status)
    }

    @Test
    fun `pregame rows go with the later ones, in the order of the start each shows`() {
        // At 22:00 Liberty is in its pregame, showing 23:00; Iowa shows 22:45. The API lists Liberty first.
        val split = listOf(liberty, iowa).map { it.rowAt(Instant.parse("2026-12-04T22:00:00Z")) }.byStatus(TimeZone.UTC)

        assertEquals(emptyList<Matchup>(), split.onAir)
        assertEquals(listOf(iowa.contentUid, liberty.contentUid), split.later.map { it.id })
    }

    @Test
    fun `a finished game shows both teams, their scores and the sport`() {
        // The saved item carries the result the API posted once the game was over.
        val row = liberty.rowAt(now = Instant.parse("2026-12-05T00:00:00Z"))

        assertEquals(BroadcastStatus.Final(endsAt = Instant.parse("2026-12-05T06:00:00Z")), row.status)
        assertEquals("Liberty", row.home.name)
        assertEquals("17", row.home.score)
        assertEquals("Jacksonville State", row.away?.name)
        assertEquals("20", row.away?.score)
        assertEquals("Football", row.sport)
        assertEquals("https://cdn.jwplayer.com/live/broadcast/HTCxSM8E.m3u8", row.streamUrl)
    }

    @Test
    fun `before the broadcast opens it shows its game's start and hides any score`() {
        val row = liberty.rowAt(now = Instant.parse("2026-12-04T20:00:00Z"))

        assertEquals(
            BroadcastStatus.StartsAt(Instant.parse("2026-12-04T23:00:00Z"), opens = Instant.parse("2026-12-04T21:30:00Z"), endsAt = Instant.parse("2026-12-05T06:00:00Z")),
            row.status,
        )
        assertNull(row.home.score)
        assertNull(row.away?.score)
    }

    @Test
    fun `a broadcast without a game has one side and keeps its title`() {
        val row = iowa.rowAt(now = Instant.parse("2026-12-05T00:00:00Z"))

        assertEquals("Iowa", row.home.name)
        assertNull(row.away)
        assertNull(row.sport)
        assertEquals("Iowa @ Pitt", row.title)
    }

    @Test
    fun `a broadcast that names no school has no home name, and reads as it did when that name was empty`() {
        // Gonzaga's game with neither a source nor the game's school.
        val noSchool = gonzaga.copy(sources = emptyList(), game = gonzaga.game?.copy(school = null))
        val game = noSchool.rowAt(savedAt)

        assertNull(game.home.name)
        assertEquals(" v Yale", game.headline)
        assertEquals(" v Yale", checkNotNull(game.playableAt(savedAt)).title)
        assertEquals(ReplayTeam(name = null, logoUrl = null), game.replayDescription(color = null).home)
        // Its game is found by the opponent alone, as with the empty name, which named no team.
        val key = checkNotNull(game.feedKey)
        assertEquals(FeedKey(sport = "wbball", start = gonzagaGame, home = null, away = "Yale"), key)
        assertEquals(" 87, Yale 45", key.playingScore(GameScore(home = "87", away = "45", state = ScoreState.Final)).title)

        // A show with no opponent either: its own title.
        val show = noSchool.copy(title = "Bulldog Talk", game = null).rowAt(savedAt)
        assertNull(show.home.name)
        assertEquals("Bulldog Talk", show.headline)
        assertEquals("Bulldog Talk", checkNotNull(show.playableAt(savedAt)).title)
        assertNull(show.feedKey)
    }

    @Test
    fun `a row carries the ids of its sources, which favorites match on`() {
        val row = liberty.rowAt(now = Instant.parse("2026-12-05T00:00:00Z"))

        assertEquals(listOf("oas-2308"), row.sourceUids)
    }

    @Test
    fun `a replay is not live, shows its final score and is dated by its game's start`() {
        val row = replay.rowAt(now = Instant.parse("2026-12-05T03:38:53Z"))

        assertEquals(BroadcastStatus.Replay(Instant.parse("2026-12-04T02:00:00Z")), row.status)
        assertEquals("74", row.home.score)
        assertEquals("75", row.away?.score)
        val playable = checkNotNull(row.toPlayable())
        assertFalse(playable.isLive)
        assertNull(playable.endsAt)
    }

    @Test
    fun `a live row plays as live until its scheduled end`() {
        val playable = checkNotNull(liberty.rowAt(now = Instant.parse("2026-12-05T00:00:00Z")).toPlayable())

        assertTrue(playable.isLive)
        assertEquals(Instant.parse("2026-12-05T06:00:00Z"), playable.endsAt)
    }

    @Test
    fun `a broadcast that has not started has nothing to play yet, though it lists a stream`() {
        val row = liberty.rowAt(now = Instant.parse("2026-12-04T20:00:00Z"))

        assertNotNull(row.streamUrl)
        assertNull(row.playableAt(Instant.parse("2026-12-04T20:00:00Z")))
        assertNull(row.playableAt(Instant.parse("2026-12-04T21:29:59Z")))
    }

    @Test
    fun `a row listed before its start plays as live once the start has come`() {
        // Listed at 20:00, so still showing its start time when tapped.
        val row = liberty.rowAt(now = Instant.parse("2026-12-04T20:00:00Z"))

        val playable = checkNotNull(row.playableAt(Instant.parse("2026-12-04T21:30:00Z")))
        assertTrue(playable.isLive)
        assertEquals(Instant.parse("2026-12-05T06:00:00Z"), playable.endsAt)
    }

    @Test
    fun `a broadcast on air and a replay play whenever they are tapped`() {
        val now = Instant.parse("2026-12-05T03:38:53Z")

        assertTrue(checkNotNull(liberty.rowAt(now).playableAt(now)).isLive)
        assertFalse(checkNotNull(replay.rowAt(now).playableAt(now)).isLive)
    }

    @Test
    fun `a broadcast that lists no stream has nothing to play`() {
        val now = Instant.parse("2026-12-05T00:00:00Z")

        assertNull(liberty.copy(playbackFormats = emptyMap()).rowAt(now).playableAt(now))
    }

    @Test
    fun `a game whose time is to be decided shows no start, before its broadcast opens or once it has`() {
        for (now in listOf(afternoon, volleyballOpens)) {
            val status = volleyball.rowAt(now).status
            assertFalse("No start is known, so none is shown: $status", status is BroadcastStatus.NotStarted)
            assertFalse("Nor is its game known to be on: $status", status is BroadcastStatus.OnAir)
        }
    }

    @Test
    fun `a game whose time is to be decided plays once its broadcast opens, with no start for the player to count from`() {
        val row = volleyball.rowAt(afternoon)

        assertNull(row.playableAt(Instant.parse("2026-12-05T23:59:59Z")))
        val playable = checkNotNull(row.playableAt(volleyballOpens))
        assertTrue(playable.isLive)
        assertEquals(volleyballEnds, playable.endsAt)
        assertNull(playable.startsAt)
        assertFalse(playable.gameOver)
    }

    @Test
    fun `a game whose time is to be decided is on its date until it opens, then open, then final once the API says it is over`() {
        val day = LocalDate(year = 2026, month = 12, day = 5)

        assertEquals(BroadcastStatus.UntimedNotOpen(day = day, kind = TimeTbd, opens = volleyballOpens, endsAt = volleyballEnds), volleyball.rowAt(afternoon).status)
        assertEquals(BroadcastStatus.UntimedOpen(day, TimeTbd, volleyballEnds), volleyball.rowAt(volleyballOpens).status)
        // A result counts from the opening, as on a broadcast with no game start.
        val over = volleyball.copy(game = volleyball.game?.copy(result = gonzagaResult))
        assertEquals(BroadcastStatus.UntimedNotOpen(day = day, kind = TimeTbd, opens = volleyballOpens, endsAt = volleyballEnds), over.rowAt(afternoon).status)
        assertEquals(BroadcastStatus.Final(volleyballEnds), over.rowAt(volleyballOpens).status)
    }

    @Test
    fun `a game whose time is to be decided goes after the timed games of its day in the listener's zone, and before the next day's`() {
        val chicago = TimeZone.of("America/Chicago")
        fun startingAt(id: String, start: String) = hockey.copy(contentUid = id, game = hockey.game?.copy(dateInfo = DateInfo(startDateTime = Instant.parse(start))))
        // 11:30 pm on the 5th in Chicago, and 12:30 am on the 6th.
        val late = startingAt(id = "late", start = "2026-12-06T05:30:00Z")
        val nextDay = startingAt(id = "next-day", start = "2026-12-06T06:30:00Z")

        val split = listOf(nextDay, volleyball, late, hockey).map { it.rowAt(afternoon) }.byStatus(chicago)

        assertEquals(listOf(hockey.contentUid, "late", volleyball.contentUid, "next-day"), split.later.map { it.id })
        // Open, it keeps its place, and is not on air.
        val open = listOf(volleyball, hockey).map { it.rowAt(volleyballOpens) }.byStatus(chicago)
        assertEquals(emptyList<Matchup>(), open.onAir)
        assertEquals(listOf(hockey.contentUid, volleyball.contentUid), open.later.map { it.id })
    }

    @Test
    fun `an all day game shows no start, and goes after the timed games of its day`() {
        val status = wrestling.rowAt(night).status

        assertFalse("No start is known, so none is shown: $status", status is BroadcastStatus.NotStarted)
        assertEquals(listOf(basketball.contentUid, wrestling.contentUid), allDayItems.map { it.rowAt(night) }.byStatus(TimeZone.of("America/Chicago")).later.map { it.id })
    }

    @Test
    fun `an all day game is on its date until it opens, then plays with no start for the player`() {
        val day = LocalDate(year = 2026, month = 12, day = 6)
        val opens = Instant.parse("2026-12-06T09:00:00Z")
        val ends = Instant.parse("2026-12-06T10:00:00Z")

        assertEquals(BroadcastStatus.UntimedNotOpen(day, AllDay, opens, ends), wrestling.rowAt(night).status)
        assertEquals(BroadcastStatus.UntimedOpen(day, AllDay, ends), wrestling.rowAt(opens).status)
        assertNull(wrestling.rowAt(night).playableAt(Instant.parse("2026-12-06T08:59:59Z")))
        assertNull(checkNotNull(wrestling.rowAt(night).playableAt(opens)).startsAt)
    }

    @Test
    fun `with no usable date, a game with no clock time is on the day its broadcast opens in the listener's zone`() {
        val chicago = TimeZone.of("America/Chicago")
        // Opens at 00:00Z on the 6th, 6:00 pm on the 5th in Chicago.
        for (startDate in listOf(null, JsonPrimitive("not a date"), JsonPrimitive(20261205))) {
            val undated = volleyball.copy(game = volleyball.game?.copy(dateInfo = DateInfo(tbd = true, startDate = startDate)))

            assertEquals(BroadcastStatus.UntimedNotOpen(day = LocalDate(year = 2026, month = 12, day = 5), kind = TimeTbd, opens = volleyballOpens, endsAt = volleyballEnds), undated.rowAt(afternoon, chicago).status)
        }
        // A date with a time of day is read by its date in UTC: here midnight in Chicago.
        val timed = volleyball.copy(game = volleyball.game?.copy(dateInfo = DateInfo(tbd = true, startDate = JsonPrimitive("2026-12-06T06:00:00.000Z"))))
        assertEquals(BroadcastStatus.UntimedNotOpen(day = LocalDate(year = 2026, month = 12, day = 6), kind = TimeTbd, opens = volleyballOpens, endsAt = volleyballEnds), timed.rowAt(afternoon, chicago).status)
    }

    @Test
    fun `school names lose the words every school shares`() {
        assertEquals("Tennessee", shortTeamName("University of Tennessee"))
        assertEquals("Liberty", shortTeamName("Liberty University"))
        assertEquals("Virginia Tech", shortTeamName("Virginia Tech"))
        assertEquals("Missouri", shortTeamName("University Of Missouri Streaming"))
        assertEquals("Purdue", shortTeamName("Purdue University Streaming"))
    }

    @Test
    fun `a team name of any length is cut to 80 characters, after the words every school shares`() {
        val longest = "a".repeat(80)
        assertEquals(longest, shortTeamName("University of $longest"))
        assertEquals(longest, shortTeamName("$longest University"))
        assertEquals(longest, shortTeamName(longest + "b"))
    }

    @Test
    fun `both teams of a game and its school have their names cut, however long the API sends them`() {
        val endless = "a ".repeat(50_000)
        val shown = "a ".repeat(40)
        val drexelGame = checkNotNull(drexel.game)
        val facts = drexel.copy(
            sources = drexel.sources.map { source -> source.copy(name = endless) },
            game = drexelGame.copy(school = drexelGame.school?.copy(name = endless), opponent = drexelGame.opponent?.copy(name = endless)),
        ).facts()

        assertEquals(shown, facts.home.name)
        assertEquals(shown, facts.away?.name)
        assertEquals(shown, facts.school?.name)
    }
}
