package app.sideline.radio.data

import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.api.encodeContexts
import app.sideline.radio.data.api.plusPage
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** What the redesign reads off a broadcast, and what its lists do with a loaded list. */
class RowsTest {

    // Saved 2026-12-05, in the API's order: Georgia Southern's final (linked to Louisiana Tech's
    // broadcast, not in the list), Rhode Island v Providence (linked, at Rhode Island), Oklahoma v
    // Michigan at a neutral site (three linked: Oklahoma in English and Spanish, Michigan), and
    // Bradley's women's basketball, with no game object.
    private val linked: List<ContentItem> = items("content-live-linked.json")
    private val georgiaSouthern = linked[0]
    private val rhodeIsland = linked[1]
    private val providence = linked[2]
    private val oklahoma = linked[3]
    private val michigan = linked[4]
    private val oklahomaSpanish = linked[5]
    private val bradley = linked[6]

    private val saved = Instant.parse("2026-12-05T06:22:19Z")

    // Oklahoma's window opened at 18:30, Michigan's and the Spanish call open at 18:45, the game is at 19:00.
    private val beforeTipOff = Instant.parse("2026-12-05T18:40:00Z")

    @Test
    fun `a game's sport, conference, school, crew and details are read off the broadcast`() {
        val row = georgiaSouthern.rowAt(saved)

        assertEquals(Sport(key = "football", label = "Football"), row.genderedSport)
        assertEquals("Football", row.sport)
        assertEquals(Conference(key = "sun_belt", name = "Sun Belt"), row.conference)
        assertEquals(
            School(
                id = "oas-869",
                name = "Georgia Southern",
                fullName = "Georgia Southern University",
                logoUrl = "https://clients.sidearmsports.com/sidearm_files/logos/sun_belt/Georgia-Southern.png",
                color = ArgbColor(0xFF041E42.toInt()),
                schoolId = 197,
            ),
            row.school,
        )
        assertEquals("Georgia Southern crew", row.crew)
        assertEquals(
            GameDetails(
                site = Site.Home,
                city = "Statesboro, GA",
                venue = "Allen E. Paulson Stadium",
                tv = "ESPN",
                tournament = "2026 Credit Union 1 Sun Belt Football Championship Presented by Visit Pensacola",
                liveStatsUrl = "https://stats.statbroadcast.com/broadcast/?id=695051",
                watchUrl = null,
                boxScoreUrl = "https://gseagles.com/boxscore.aspx?id=17917",
            ),
            row.game,
        )
    }

    @Test
    fun `blank channel, tournament and venue are none, and a neutral site is read`() {
        val details = checkNotNull(oklahoma.rowAt(beforeTipOff).game)

        assertEquals(Site.Neutral, details.site)
        assertEquals("FOX", details.tv)
        assertNull(details.tournament)
        assertNull(details.venue)
        assertNull(rhodeIsland.rowAt(beforeTipOff).game?.tv)
    }

    @Test
    fun `a broadcast with no game takes its sport and conference from its contexts, and its row label stays as it was`() {
        val row = bradley.rowAt(beforeTipOff)

        assertEquals(Sport(key = "wbball", label = "Women's basketball"), row.genderedSport)
        assertEquals(Conference(key = "missouri_v", name = "Missouri Valley"), row.conference)
        assertNull(row.sport)
        assertNull(row.game)
        assertEquals("Bradley crew", row.crew)
        assertEquals(emptyList<Crew>(), row.crews)
    }

    @Test
    fun `a linked broadcast not in the list is still a crew, its status from its own window and the row's game`() {
        val crew = georgiaSouthern.rowAt(saved).crews.single()

        assertEquals("latech:allaccess-Live-11376", crew.id)
        assertEquals("Louisiana Tech crew", crew.label)
        assertEquals("oas-1441", crew.school?.id)
        // Its window ends at 05:30, Georgia Southern's at 07:00; the game's result makes both final.
        assertEquals(BroadcastStatus.Final(Instant.parse("2026-12-05T05:30:00Z")), crew.status)
        assertEquals("https://img.leanstream.co/LF2701-MP3", crew.streamUrl)
    }

    @Test
    fun `two linked broadcasts by one school are named by their titles, another school's by its crew`() {
        val row = oklahoma.rowAt(beforeTipOff)

        assertEquals("Oklahoma vs. Michigan", row.crew)
        assertEquals(listOf("Oklahoma vs. Michigan - Spanish", "Michigan crew"), row.crews.map { it.label })
        assertEquals("Michigan crew", michigan.rowAt(beforeTipOff).crew)
        assertEquals(listOf("Oklahoma vs. Michigan", "Oklahoma vs. Michigan - Spanish"), michigan.rowAt(beforeTipOff).crews.map { it.label })
    }

    @Test
    fun `each crew plays from when its own window opens, under the row's title and sport as the row words them`() {
        val row = oklahoma.rowAt(beforeTipOff)
        val michiganCrew = row.crews.single { it.id == michigan.contentUid }
        val gameStart = Instant.parse("2026-12-05T19:00:00Z")
        val opens = Instant.parse("2026-12-05T18:45:00Z")
        val ends = Instant.parse("2026-12-05T23:00:00Z")

        assertEquals(BroadcastStatus.Pregame(time = gameStart, endsAt = ends), row.status)
        assertEquals(BroadcastStatus.StartsAt(gameStart, opens, ends), michiganCrew.status)
        assertNull(row.playableAt(michiganCrew, beforeTipOff))
        val playable = checkNotNull(row.playableAt(michiganCrew, opens))
        assertEquals(michigan.contentUid, playable.id)
        assertEquals("https://img.leanstream.co/IM4002-MP3", playable.streamUrl)
        assertEquals("Oklahoma v Michigan", playable.title)
        assertEquals("Women's basketball", playable.subtitle)
        assertEquals("https://clients.sidearmsports.com/sidearm_files/logos/big_ten/michigan_logo_200x200.png", playable.artworkUrl)
        assertTrue(playable.isLive)
        assertEquals(ends, playable.endsAt)
        assertEquals(gameStart, playable.startsAt)
        assertFalse(playable.gameOver)
    }

    @Test
    fun `a broadcast with no sport plays under the name of the school it is by`() {
        val row = items("content-live-saved-1212.json").single { it.title == "South Carolina vs Wofford" }.rowAt(Instant.parse("2026-12-12T21:00:00Z"))

        assertNull(row.genderedSport ?: row.sport)
        assertEquals("South Carolina", row.toPlayable()?.subtitle)
    }

    @Test
    fun `with scores off a finished game's box score and live stats go with its score, and nothing else changes`() {
        val row = georgiaSouthern.rowAt(saved)

        val quiet = row.withoutScores()

        assertEquals(
            row.copy(home = row.home.withoutScore(), away = row.away?.withoutScore(), game = row.game?.copy(liveStatsUrl = null, boxScoreUrl = null)),
            quiet,
        )
        // A replay is finished too.
        val replay = items("content-replays-page1.json")[1].rowAt(saved)
        assertNull(replay.withoutScores().game?.liveStatsUrl)
    }

    @Test
    fun `with scores off a game on air keeps its live stats`() {
        val row = rhodeIsland.rowAt(Instant.parse("2026-12-05T17:30:00Z"))

        assertTrue(row.status is BroadcastStatus.OnAir)
        assertEquals(row.game, row.withoutScores().game)
        assertEquals("https://stats.statbroadcast.com/broadcast/?id=684124", row.withoutScores().game?.liveStatsUrl)
    }

    @Test
    fun `linked broadcasts are one row, the home team's or the first listed at a neutral site`() {
        val rows = linked.map { it.rowAt(beforeTipOff) }.linkedAsRows(starred = emptySet())

        assertEquals(listOf(georgiaSouthern, rhodeIsland, oklahoma, bradley).map { it.contentUid }, rows.map { it.id })
        // Listed second, the home team's crew still represents the game.
        assertEquals(listOf(rhodeIsland.contentUid), listOf(providence, rhodeIsland).map { it.rowAt(beforeTipOff) }.linkedAsRows(emptySet()).map { it.id })
    }

    @Test
    fun `a starred school's crew represents its game, in the place of the game's first broadcast`() {
        val all = linked.map { it.rowAt(beforeTipOff) }

        assertEquals(listOf(georgiaSouthern, providence, oklahoma, bradley).map { it.contentUid }, all.linkedAsRows(setOf("oas-1499")).map { it.id })
        assertEquals(listOf(georgiaSouthern, rhodeIsland, michigan, bradley).map { it.contentUid }, all.linkedAsRows(setOf("oas-1344")).map { it.id })
        // Both schools starred: the first listed.
        assertEquals(oklahoma.contentUid, all.linkedAsRows(setOf("oas-1344", "oas-1680"))[2].id)
    }

    @Test
    fun `a countdown or tailgate show linked to a game does not stand for it, starred or not`() {
        // Duke's countdown show (17:45 to 18:40Z) is linked to its game at 19:00Z, both at home; Army's
        // two tailgate shows (18:00 to 19:30Z, listed first) to its game against Navy at 20:00Z.
        val shows = items("content-upcoming-shows.json").map { it.rowAt(saved) }
        val game = listOf("duke:allaccess-Live-1593", "goarmy:allaccess-Live-3438")

        assertEquals(listOf(false, true, false, false, true), shows.map { it.carriesGame })
        assertEquals(game, shows.linkedAsRows(emptySet()).map { it.id })
        assertEquals(game, shows.linkedAsRows(setOf("oas-1693", "oas-1047")).map { it.id })
        // The game's row offers the shows as crews, named by their titles.
        assertEquals(listOf("Army Football Tailgate Show", "Army Football Tailgate Show"), shows.linkedAsRows(emptySet())[1].crews.map { it.label })
        // Nothing is lost when the shows are all there is.
        assertEquals(listOf("duke:allaccess-Live-1592"), shows.take(1).linkedAsRows(emptySet()).map { it.id })
    }

    @Test
    fun `a replay and a broadcast with no game start carry their game`() {
        assertTrue(items("content-replays-page1.json").all { it.rowAt(saved).carriesGame })
        assertTrue(bradley.rowAt(saved).carriesGame)
        assertTrue(items("content-upcoming-unlinked.json").all { it.rowAt(saved).carriesGame })
    }

    @Test
    fun `two broadcasts of one game that the API does not link stay two rows`() {
        // South Dakota State v Idaho on 12 December, each school's own broadcast.
        val rows = items("content-upcoming-unlinked.json").map { it.rowAt(beforeTipOff) }

        assertEquals(rows, rows.linkedAsRows(emptySet()))
        assertEquals(listOf("South Dakota State crew", "Idaho crew"), rows.map { it.crew })
    }

    @Test
    fun `replays linked across two pages become one row`() {
        val shown = items("content-replays-page1.json").plusPage(items("content-replays-page2.json")).map { it.rowAt(saved) }

        val rows = shown.linkedAsRows(emptySet()).map { it.id }
        val starred = shown.linkedAsRows(setOf("oas-1344")).map { it.id }

        val first = listOf("miamiohio:allaccess-Archive-6891", "wakeforest:allaccess-Archive-5394", "wku:allaccess-Archive-4103")
        assertEquals(first + listOf("oklahoma:allaccess-Archive-16321", "emu:allaccess-Archive-1273"), rows)
        assertEquals(first + listOf("umichigan:allaccess-Archive-35348", "emu:allaccess-Archive-1273"), starred)
    }

    @Test
    fun `the chips are the list's sports and then its conferences, each in a fixed order`() {
        val rows = linked.map { it.rowAt(beforeTipOff) }

        assertEquals(
            listOf("Football", "Men's basketball", "Women's basketball", "Atlantic 10", "Big East", "Big Ten", "Missouri Valley", "SEC", "Sun Belt"),
            rows.chips().map { it.label },
        )
        assertEquals(rows.chips(), rows.reversed().chips())
    }

    @Test
    fun `a chip keeps the rows of its sport or its conference, and asks the server for the same`() {
        val rows = linked.map { it.rowAt(beforeTipOff) }
        val chips = rows.chips().associateBy { it.label }
        val womens = chips.getValue("Women's basketball")
        val sec = chips.getValue("SEC")

        assertEquals(listOf(oklahoma, michigan, oklahomaSpanish, bradley).map { it.contentUid }, rows.filteredBy(womens).map { it.id })
        assertEquals(listOf(oklahoma, oklahomaSpanish).map { it.contentUid }, rows.filteredBy(sec).map { it.id })
        assertEquals("sport=wbball", encodeContexts(listOf(womens.filter)))
        assertEquals("conference=sec", encodeContexts(listOf(sec.filter)))
    }

    @Test
    fun `today's rows are in the order Tonight and the launch put them in`() {
        // Gonzaga's game is final, North Dakota State's on air, Arkansas's still to come.
        val rows = items("content-live-final.json").map { it.rowAt(saved) }
        val gonzaga = setOf("oas-1503")
        val zone = TimeZone.of("America/Chicago")

        assertEquals(listOf("gonzaga:allaccess-Live-499", "gobison:allaccess-Live-4939", "uark:allaccess-Live-912"), rows.todayRows(gonzaga, zone).inOrder.map { it.id })
        assertEquals(listOf("gobison:allaccess-Live-4939", "uark:allaccess-Live-912", "gonzaga:allaccess-Live-499"), rows.todayRows(emptySet(), zone).inOrder.map { it.id })
        // The launch's own order before it called todayRows.
        for (starred in listOf(gonzaga, emptySet())) {
            val (mine, others) = rows.partition { row -> row.sourceUids.any(starred::contains) }
            val before = mine.byStatus(zone).let { it.onAir + it.later + it.finished } + others.byStatus(zone).let { it.onAir + it.later + it.finished }
            assertEquals(before, rows.todayRows(starred, zone).inOrder)
        }
    }

    @Test
    fun `a school is found by its short or full name, ignoring case`() {
        val tennessee = JSON.decodeFromString<List<Source>>(fixture("sources-four.json"))[0].toSchool()

        assertEquals("Tennessee", tennessee.name)
        assertTrue(tennessee.matches("tenn"))
        assertTrue(tennessee.matches("UNIVERSITY OF T"))
        assertFalse(tennessee.matches("vols"))
    }

    @Test
    fun `the national shows and the conference network are told apart by their tags, and a school lists its sports`() {
        val sources = JSON.decodeFromString<List<Source>>(fixture("sources-tagged.json")).associateBy { it.sourceUid }

        assertEquals(
            mapOf(
                "oas-2058" to SourceKind.NationalProgramming,
                "oas-2052" to SourceKind.ConferenceNetwork,
                "oas-2063" to SourceKind.NationalProgramming,
                "oas-1474" to SourceKind.School,
                "oas-2482" to SourceKind.NationalProgramming,
                "oas-2114" to SourceKind.NationalProgramming,
            ),
            sources.mapValues { it.value.kind },
        )
        // In the API's order, as the school page (frame 14) draws them.
        assertEquals(listOf("Football", "Men's basketball", "Men's hockey", "Women's basketball", "Women's hockey"), sources.getValue("oas-1474").sports.map { it.label })
        // "general" is no sport.
        assertEquals(emptyList<Sport>(), sources.getValue("oas-2058").sports)
    }

    @Test
    fun `a show carries its episode count and links, and an episode its show`() {
        val show = JSON.decodeFromString<ContentItem>(fixture("podcast-show.json")).toPodcastShow()
        val episode = items("episodes-latest.json")[0].toPodcastEpisode()

        assertEquals(211, show.episodeCount)
        assertEquals("https://podcasts.apple.com/podcast/id1478310539", show.appleLink)
        assertEquals("https://open.spotify.com/show/2aHp0utIeuU40sRYzOWhcZ", show.spotifyLink)
        assertEquals("umichigan:podcast-754ef3bbc640e991885d6d47e45666d5", episode.showId)
    }

    private fun items(name: String): List<ContentItem> = JSON.decodeFromString(fixture(name))

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()
}
