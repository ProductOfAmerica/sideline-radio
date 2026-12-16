package app.sideline.radio.data.scores

import app.sideline.radio.data.Matchup
import app.sideline.radio.data.rowsAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private const val MISSISSIPPI_STATE = "msstate:allaccess-Live-8011"
private const val OK_STATE_GAME = "s:40~l:41~e:401906811"

/** Varsity Network's broadcasts (ScoreFixtures) finding their games in the feed of the same moment. */
class GameMatchTest {

    // The men's scoreboard recording's Live list and games at its end, with the rows of the Live list of 17:38Z
    // it does not hold, such as Oklahoma's crew of Oklahoma State v Oklahoma.
    private val rows = scoreboardLiveList().rowsAt(Instant.parse("2026-12-12T20:25:48Z")).let { scoreboard ->
        scoreboard + liveList().rowsAt(Instant.parse("2026-12-12T17:38:29Z")).filter { row -> scoreboard.none { kept -> kept.id == row.id } }
    }
    private val games = eventsOf(scoreboardEndCheckpoint())

    @Test
    fun `a broadcast's key is its sport, its game's start and the names its row shows`() {
        // The API's opponent is "Villanova " and its school "University of Wisconsin".
        assertEquals(FeedKey(sport = "mbball", start = Instant.parse("2026-12-12T17:00:00Z"), home = "Wisconsin", away = "Villanova"), key("wisconsin:allaccess-Live-904"))
    }

    @Test
    fun `a broadcast finds its game, its own school on its side whichever team ESPN calls home`() {
        val match = checkNotNull(key(MISSISSIPPI_STATE).matchIn(games))

        assertEquals("s:40~l:41~e:401906797", match.event.uid)
        // ESPN's away team.
        assertEquals(FeedTeam(id = "344", location = "Mississippi State", shortDisplayName = "Mississippi St", abbreviation = "MSST", score = "0"), match.home)
        assertEquals(FeedTeam(id = "269", location = "Marquette", shortDisplayName = "Marquette", abbreviation = "MARQ", score = "0"), match.away)
    }

    @Test
    fun `both crews of one game find it, each its own way round, though one school's name begins the other's`() {
        val oklahoma = checkNotNull(key("oklahoma:allaccess-Live-2585").matchIn(games))
        val oklahomaState = checkNotNull(key("okstate:allaccess-Live-6922").matchIn(games))

        assertEquals("s:40~l:41~e:401906811", oklahoma.event.uid)
        assertEquals(oklahoma.event, oklahomaState.event)
        assertEquals(listOf("201", "197"), listOf(oklahoma.home.id, oklahoma.away.id))
        assertEquals(listOf("197", "201"), listOf(oklahomaState.home.id, oklahomaState.away.id))
    }

    @Test
    fun `the same two teams are a match within an hour of the start, and no match on another day`() {
        val milwaukee = key("uwmilwaukee:allaccess-Live-165")

        assertEquals("s:40~l:41~e:401926871", milwaukee.copy(start = milwaukee.start.plus(32.minutes)).matchIn(games)?.event?.uid)
        assertNull(milwaukee.copy(start = milwaukee.start.plus(1.days)).matchIn(games))
    }

    @Test
    fun `with one name naming a team, the game starting the same minute matches, the other team on the other side, and one starting later does not`() {
        // Connecticut's broadcast of its game with Kansas as Varsity Network keyed it on 2026-12-12
        // (uconn:allaccess-Live-7504), where ESPN's location is "UConn".
        val connecticut = FeedKey(sport = "mbball", start = Instant.parse("2026-12-13T01:00:00Z"), home = "Connecticut", away = "Kansas")

        val match = checkNotNull(connecticut.matchIn(games))

        assertEquals("s:40~l:41~e:401909792", match.event.uid)
        assertEquals(listOf("UConn", "Kansas"), listOf(match.home.location, match.away.location))
        assertNull(connecticut.copy(start = connecticut.start.plus(20.minutes)).matchIn(games))
    }

    @Test
    fun `a broadcast that names no school finds its game by its opponent alone, as an empty name did`() {
        val kansas = FeedKey(sport = "mbball", start = Instant.parse("2026-12-13T01:00:00Z"), home = null, away = "Kansas")

        val match = checkNotNull(kansas.matchIn(games))

        assertEquals("s:40~l:41~e:401909792", match.event.uid)
        assertEquals(listOf("UConn", "Kansas"), listOf(match.home.location, match.away.location))
        assertEquals(match, kansas.copy(home = "").matchIn(games))
    }

    @Test
    fun `a rank or seed before a name, in each form Varsity Network writes, is not part of it`() {
        val okState = key(OK_STATE)
        val forms = listOf("#7 ", "#14/15 ", "#11/#12 ", "(15) ", "(RV) ", "(18/17) ", "(RV/NR) ", "15/15 ", "No 11/9 ", "No. 12/11 ", "No. 24/RV ", "5-seed ", "#24 (7) ")

        for (form in forms) {
            assertEquals(form, OK_STATE_GAME, okState.copy(home = form + okState.home, away = form + okState.away).matchIn(games)?.event?.uid)
        }
        // Cut as the API's names are, once the rank is off: "No. 24 University of North Carolina" was one on 2026-12-12.
        assertEquals(OK_STATE_GAME, okState.copy(away = "No. 24 University of Oklahoma").matchIn(games)?.event?.uid)
    }

    @Test
    fun `each alias row, and each short name or abbreviation that took a row's place, names its team, the broadcasts of their evidence finding their games`() {
        val broadcasts = aliasBroadcasts().rowsAt(Instant.parse("2026-12-13T02:00:00Z"))

        assertEquals(
            mapOf(
                "davidson:allaccess-Archive-2460" to "s:40~l:41~e:401925776",
                "davidson:allaccess-Live-1554" to "s:40~l:41~e:401922287",
                "olemiss:allaccess-Live-1394" to "s:40~l:41~e:401917986",
                "luc:allaccess-Live-279" to "s:40~l:41~e:401921178",
                "kstate:allaccess-Archive-24973" to "s:40~l:41~e:401909802",
                "utexas:allaccess-Live-935" to "s:40~l:41~e:401906872",
                "dartmouth:allaccess-Archive-8396" to "s:40~l:41~e:401920240",
                "olemiss:allaccess-Live-1426" to "s:40~l:54~e:401924636",
                "usc:allaccess-Archive-9864" to "s:40~l:54~e:401927109",
            ),
            broadcasts.associate { row -> row.id to row.feedKey?.matchIn(aliasGames())?.event?.uid },
        )
        // A minute off, only both names match: so each row or field matches on its own, but Dartmouth's, whose
        // opponent ESPN names "Maine Maritime", not "Maine Maritime Academy", and which the row above matches alone.
        val minuteOff = broadcasts.filter { row -> row.feedKey?.let { key -> key.copy(start = key.start.plus(60.seconds)) }?.matchIn(aliasGames()) != null }
        assertEquals(broadcasts.map { it.id } - "dartmouth:allaccess-Archive-8396", minuteOff.map { it.id })
        // Sides by name: Loyola Chicago's crew has Loyola Chicago on its side, ESPN's home team.
        val loyola = checkNotNull(checkNotNull(broadcasts.single { it.id == "luc:allaccess-Live-279" }.feedKey).matchIn(aliasGames()))
        assertEquals(listOf("2350", "85"), listOf(loyola.home.id, loyola.away.id))
    }

    @Test
    fun `in basketball a team's short name and its abbreviation name it, where Varsity Network spells its location otherwise`() {
        val broadcasts = aliasBroadcasts().rowsAt(Instant.parse("2026-12-13T02:00:00Z")).associateBy { it.id }
        // Opponents as Varsity Network wrote them: "IU Indy", IU Indianapolis's short name; "SC State", South Carolina
        // State's (women's); "ULM", UL Monroe's abbreviation, whose short name is "UL Monroe".
        val opponents = mapOf("kstate:allaccess-Archive-24973" to "85", "olemiss:allaccess-Live-1426" to "2569", "olemiss:allaccess-Live-1394" to "2433")

        for ((id, team) in opponents) {
            val key = checkNotNull(broadcasts.getValue(id).feedKey)
            // A minute off, so that only both names match.
            assertEquals(id, team, key.copy(start = key.start.plus(60.seconds)).matchIn(aliasGames())?.away?.id)
        }
    }

    @Test
    fun `a name equal to one team's location names only that team, though it begins other teams' locations and short names`() {
        val games = eventsOf(RECORDINGS.single { it.topic == "scoreboard-basketball-womens-college-basketball-50" }.endCheckpoint())
        // "Utah" begins the location and short name of Utah State (19:00Z), Utah Tech (20:00Z) and Utah Valley (22:00Z).
        // Utah's game with Green Bay is at 21:00Z, so Utah Tech's and Utah Valley's start within its window; each of the
        // three is also asked alone, at its own start.
        val others = games.filter { game -> game.teams.any { team -> team.location.startsWith("Utah ") && team.shortDisplayName.startsWith("Utah ") } }
        assertEquals(setOf("s:40~l:54~e:401927020", "s:40~l:54~e:401923005", "s:40~l:54~e:401923136"), others.map { it.uid }.toSet())

        for (other in others) {
            assertNull(other.uid, FeedKey(sport = "wbball", start = other.start, home = "Utah", away = "Green Bay").matchIn(listOf(other)))
        }
        val utah = checkNotNull(FeedKey(sport = "wbball", start = Instant.parse("2026-12-12T21:00:00Z"), home = "Utah", away = "Green Bay").matchIn(games))
        assertEquals("s:40~l:54~e:401918938", utah.event.uid)
        assertEquals("254", utah.home.id)
    }

    @Test
    fun `a string that names two teams of a sport names neither, whether one or both are on the board`() {
        // In ESPN's football team list (2026-12-13) "OSU" is the abbreviation of Ohio State (194) and of Ohio State
        // Newark (3161), so football reads no abbreviation. Each team as listed, in a game at the same start.
        val start = Instant.parse("2026-12-06T17:00:00Z")
        val ohioState = FeedEvent(
            uid = "s:20~l:23~e:1",
            start = start,
            phase = Phase.Pre,
            shortDetail = "",
            teams = listOf(FeedTeam(id = "194", location = "Ohio State", shortDisplayName = "Ohio State", abbreviation = "OSU", score = "0"), FeedTeam(id = "84", location = "Indiana", shortDisplayName = "Indiana", abbreviation = "IU", score = "0")),
        )
        val newark = FeedEvent(
            uid = "s:20~l:23~e:2",
            start = start,
            phase = Phase.Pre,
            shortDetail = "",
            teams = listOf(FeedTeam(id = "3161", location = "Ohio State Newark", shortDisplayName = "Osunewark", abbreviation = "OSU", score = "0"), FeedTeam(id = "2646", location = "Thomas More", shortDisplayName = "Thomas More", abbreviation = "TMOR", score = "0")),
        )

        for (board in listOf(listOf(ohioState), listOf(ohioState, newark))) {
            // "vs. TBD", Varsity Network's opponent of a game not yet set (2026-12-05), names no team.
            assertEquals(ohioState, FeedKey(sport = "football", start = start, home = "Ohio State", away = "vs. TBD").matchIn(board)?.event)
            assertNull(FeedKey(sport = "football", start = start, home = "OSU", away = "vs. TBD").matchIn(board))
        }
    }

    @Test
    fun `yesterday's final of the same two teams, with today's game absent, is no match`() {
        assertNull(minnesota().matchIn(eventsOf(hockeyFriday())))
    }

    @Test
    fun `of a hockey series, the broadcast's own night's game matches`() {
        // Minnesota at Michigan State: Friday's final at 2026-12-12 00:00Z, Saturday's game at 2026-12-13 00:00Z.
        val match = checkNotNull(minnesota().matchIn(eventsOf(hockeyFriday()) + eventsOf(hockeyEndCheckpoint())))

        assertEquals("s:70~l:91~e:401923172", match.event.uid)
        assertEquals(listOf("135", "127"), listOf(match.home.id, match.away.id))
    }

    @Test
    fun `a name that begins two other teams' names names only its own team`() {
        val saturday = eventsOf(hockeyEndCheckpoint())
        // "Minnesota" begins "Minnesota State" (v Lake Superior State at 23:07Z) and "Minnesota Duluth" (v North
        // Dakota at 00:07Z), both on the board with Minnesota's game at 00:00Z.
        assertEquals("s:70~l:91~e:401923172", minnesota().matchIn(saturday)?.event?.uid)
        // Names that only begin a game's teams' names are no match: the rule before took this key to Minnesota State's game.
        assertNull(FeedKey(sport = "mhockey", start = Instant.parse("2026-12-12T23:07:00Z"), home = "Minnesota", away = "Lake Superior").matchIn(saturday))
    }

    @Test
    fun `a broadcast of each sport added finds its game on its sport's topics as recorded`() {
        val broadcasts = topicBroadcasts().rowsAt(Instant.parse("2026-12-13T02:01:09Z"))

        assertEquals(
            mapOf(
                "kstate:allaccess-Live-6312" to "s:40~l:54~e:401906992",
                // Army v Navy on football's group 80 topic, South Dakota at Tarleton State on group 81's.
                "goarmy:allaccess-Live-3438" to "s:20~l:23~e:401862844",
                "usd:allaccess-Live-2092" to "s:20~l:23~e:401934113",
                "minnesota:allaccess-Archive-13959" to "s:70~l:92~e:401903793",
            ),
            broadcasts.associate { row -> row.id to row.feedKey?.let { key -> key.matchIn(topicsOf(key.sport).flatMap { topic -> eventsOf(RECORDINGS.single { recording -> recording.topic == topic }.endCheckpoint()) }) }?.event?.uid },
        )
    }

    @Test
    fun `a key finds the same game, or none, reading only the games that start near it as reading all`() {
        val keys = (
            rows + hockeyLiveList().rowsAt(Instant.parse("2026-12-13T01:56:33Z")) + aliasBroadcasts().rowsAt(Instant.parse("2026-12-13T02:00:00Z")) +
                topicBroadcasts().rowsAt(Instant.parse("2026-12-13T02:01:09Z"))
            ).mapNotNull(Matchup::feedKey)
        // Each also moved to the window's edges and just past them, where a game is near or no longer is.
        val edge = START_WINDOW + 1.nanoseconds
        val moved = keys.flatMap { key -> listOf(START_WINDOW, -START_WINDOW, edge, -edge, 32.minutes).map { by -> key.copy(start = key.start + by) } }
        val boards = listOf(games, eventsOf(hockeyEndCheckpoint()), aliasGames()) + RECORDINGS.map { recording -> eventsOf(recording.endCheckpoint()) }
        // Games at each key's moved starts, so that the edges are reached.
        val atEdges = boards.map { events -> events + keys.flatMap { key -> events.filter { event -> event.start == key.start }.map { event -> event.copy(start = event.start + START_WINDOW) } } }

        val found = (boards + atEdges).sumOf { events -> matchesFound(events, keys + moved) }
        assertTrue(found > 100)
    }

    private fun key(id: String): FeedKey = checkNotNull(rows.single { it.id == id }.feedKey)

    // Minnesota's broadcast of its game at Michigan State on 2026-12-13 at 00:00Z.
    private fun minnesota(): FeedKey = checkNotNull(hockeyLiveList().rowsAt(Instant.parse("2026-12-13T01:56:33Z")).single { it.id == "minnesota:allaccess-Live-5965" }.feedKey)

    /** How many of [keys] find a game in [events], each finding the same one read from all the games as from those near its start. */
    private fun matchesFound(events: List<FeedEvent>, keys: List<FeedKey>): Int {
        val byStart = GamesByStart(events)
        return keys.count { key ->
            val match = key.matchIn(events)
            assertEquals(match, key.matchIn(byStart))
            match != null
        }
    }
}
