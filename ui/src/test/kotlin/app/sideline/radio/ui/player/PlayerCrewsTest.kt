package app.sideline.radio.ui.player

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.headline
import app.sideline.radio.data.rowAt
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.playback.loaded
import app.sideline.radio.ui.components.CrewOption
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** The player's crew switch: its options, which can play, and the page while another crew of its game plays; and the title, line and star above it. */
class PlayerCrewsTest {

    // Start times are written in the listener's zone: here New York, where the game is at 2:00 pm.
    private val newYork = TimeZone.of("America/New_York")

    // Oklahoma's window opened at 18:30Z; Michigan's and Oklahoma's Spanish call open at 18:45Z; the game is at 19:00Z.
    // Each lists itself first in its alternates: Oklahoma's are Oklahoma, the Spanish call, Michigan.
    private val linked = linkedItems()
    private val oklahomaId = linked[3].contentUid
    private val michiganId = linked[4].contentUid
    private val spanishId = linked[5].contentUid
    private val beforeTipOff = Instant.parse("2026-12-05T18:40:00Z")
    private val othersOpen = Instant.parse("2026-12-05T18:45:00Z")
    private val oklahoma = linked[3].rowAt(beforeTipOff, newYork)
    private val michigan = linked[4].rowAt(beforeTipOff, newYork)

    @Test
    fun `the options are the loaded broadcast first, then its crews in the API's order, and none without crews`() {
        assertEquals(listOf(oklahomaId, spanishId, michiganId), crewOrder(oklahoma))
        assertEquals(listOf(michiganId, oklahomaId, spanishId), crewOrder(michigan))
        // Bradley's game links no other broadcast.
        assertEquals(emptyList<String>(), crewOrder(linked[6].rowAt(beforeTipOff, newYork)))
    }

    @Test
    fun `a crew nothing names keeps no label, and does not take the loaded broadcast's`() {
        // Michigan's call as an alternate with no title and no school.
        val unnamed = linked[3].copy(alternates = linked[3].alternates.map { if (it.contentUid == michiganId) it.copy(title = null, sources = emptyList()) else it })
        val row = unnamed.rowAt(othersOpen, newYork)
        val options = crewOptions(row, crewOrder(row), othersOpen, newYork)

        assertNull(row.crews.single { it.id == michiganId }.label)
        assertNull(options.single { it.id == michiganId }.label)
        assertEquals("Oklahoma vs. Michigan", options.single { it.id == oklahomaId }.label)
    }

    @Test
    fun `each option is named as the data layer names its crew, and one not open yet says when the game starts`() {
        val order = crewOrder(oklahoma)
        assertEquals(
            listOf(
                CrewOption.Choosable(id = oklahomaId, label = "Oklahoma vs. Michigan"),
                CrewOption.Unavailable(id = spanishId, label = "Oklahoma vs. Michigan - Spanish", note = "Starts at 2:00 pm"),
                CrewOption.Unavailable(id = michiganId, label = "Michigan crew", note = "Starts at 2:00 pm"),
            ),
            crewOptions(oklahoma, order, beforeTipOff, newYork),
        )
        assertEquals(
            listOf(
                CrewOption.Choosable(id = oklahomaId, label = "Oklahoma vs. Michigan"),
                CrewOption.Choosable(id = spanishId, label = "Oklahoma vs. Michigan - Spanish"),
                CrewOption.Choosable(id = michiganId, label = "Michigan crew"),
            ),
            crewOptions(oklahoma, order, othersOpen, newYork),
        )
        // The same names from the other crew's record.
        assertEquals(
            listOf("Michigan crew", "Oklahoma vs. Michigan", "Oklahoma vs. Michigan - Spanish"),
            crewOptions(michigan, crewOrder(michigan), othersOpen, newYork).map(CrewOption::label),
        )
    }

    @Test
    fun `choosing a crew plays it once its window has opened, under the loaded record's title`() {
        assertNull(crewPlayable(oklahoma, michiganId, beforeTipOff))
        val michiganCall = checkNotNull(crewPlayable(oklahoma, michiganId, othersOpen))
        assertEquals(michiganId, michiganCall.id)
        assertEquals("Oklahoma v Michigan", michiganCall.title)
        assertTrue(michiganCall.isLive)
        // The record's own broadcast, chosen again after another crew of its game.
        assertEquals(oklahomaId, crewPlayable(oklahoma, oklahomaId, beforeTipOff)?.id)
    }

    @Test
    fun `the switch looks again when the next crew opens, and not once all are open`() {
        assertEquals(othersOpen, nextOpening(oklahoma, beforeTipOff))
        assertNull(nextOpening(oklahoma, othersOpen))
    }

    @Test
    fun `another crew of the game on screen leaves the page as it is, and is drawn with it`() {
        val loaded = PlayerPageState.Loading
            .on(PlayerPageEvent.ItemChanged(oklahomaId))
            .on(PlayerPageEvent.Fetched(oklahomaId, PlayerDetails.Broadcast(oklahoma)))
        assertEquals(PlayerPageState.Loaded(oklahomaId, PlayerDetails.Broadcast(oklahoma), listOf(oklahomaId, spanishId, michiganId)), loaded)

        // Nothing to fetch: the view model asks again only from Loading.
        assertSame(loaded, loaded.on(PlayerPageEvent.ItemChanged(michiganId)))
        assertSame(loaded, loaded.on(PlayerPageEvent.ItemChanged(michiganId)).on(PlayerPageEvent.ItemChanged(oklahomaId)))
        assertSame(loaded, loaded.shownFor(michiganId))
        assertSame(loaded, loaded.shownFor(oklahomaId))
    }

    @Test
    fun `another game leaves nothing of the record on screen, and a failed fetch shows what the player knows`() {
        val loaded = PlayerPageState.Loading.on(PlayerPageEvent.Fetched(oklahomaId, PlayerDetails.Broadcast(oklahoma)))
        val rhodeIsland = linked[1].contentUid
        assertNull(loaded.shownFor(rhodeIsland))
        assertEquals(PlayerPageState.Loading, loaded.on(PlayerPageEvent.ItemChanged(rhodeIsland)))
        assertEquals(PlayerPageState.Failed, loaded.on(PlayerPageEvent.ItemChanged(rhodeIsland)).on(PlayerPageEvent.FetchFailed))
        // A record arriving that nothing asked for is a bug.
        assertTrue(runCatching { loaded.on(PlayerPageEvent.Fetched(michiganId, PlayerDetails.Broadcast(michigan))) }.isFailure)
    }

    @Test
    fun `activeSchool follows whichever crew is currently loaded and hides for podcasts or unresolved items`() {
        val details = PlayerDetails.Broadcast(oklahoma)
        assertEquals("Oklahoma", activeSchool(details, oklahomaId)?.name)
        assertEquals("Oklahoma", activeSchool(details, spanishId)?.name)
        assertEquals("Michigan", activeSchool(details, michiganId)?.name)
        assertNull(activeSchool(PlayerDetails.Episode(publishedAt = beforeTipOff, show = null, today = ListenerDay(beforeTipOff, newYork), school = null), "ep-1"))
        assertNull(activeSchool(null, oklahomaId))
    }

    @Test
    fun `a broadcast's title and line read as its row's, with no score, and as the player was given them until its record comes`() {
        // As the media session has them.
        val player = NowPlaying(loaded(oklahomaId, isLive = true, title = oklahoma.headline, subtitle = oklahoma.sport))
        val details = PlayerDetails.Broadcast(oklahoma)
        assertEquals("Oklahoma v Michigan", playerTitle(player, details))
        assertEquals("Women's basketball", playerSubtitle(player, details))

        val scored = oklahoma.copy(home = oklahoma.home.copy(score = "70"), away = oklahoma.away?.copy(score = "64"))
        assertEquals("Oklahoma v Michigan", playerTitle(player, PlayerDetails.Broadcast(scored)))

        // A show with no opponent: its own title, and its school, as its row has them.
        val show = oklahoma.copy(title = "Sooner Sports Talk", away = null)
        assertEquals("Sooner Sports Talk", playerTitle(player, PlayerDetails.Broadcast(show)))
        assertEquals("Oklahoma", playerSubtitle(player, PlayerDetails.Broadcast(show)))

        assertEquals("Oklahoma and Michigan", playerTitle(player, null))
        assertEquals("Basketball", playerSubtitle(player, null))
    }

    @Test
    fun `two crews share the switch over the timeline, one not open yet among them, and more become a list`() {
        assertTrue(crewsInSwitch(listOf(CrewOption.Choosable(id = "a", label = "Georgia crew"), CrewOption.Choosable(id = "b", label = "Texas crew"))))
        assertTrue(crewsInSwitch(listOf(CrewOption.Choosable(id = "a", label = "Georgia crew"), CrewOption.Unavailable(id = "b", label = "Texas crew", note = "Starts at 2:00 pm"))))
        assertFalse(crewsInSwitch(crewOptions(oklahoma, crewOrder(oklahoma), othersOpen, newYork)))
        assertFalse(crewsInSwitch(emptyList()))
    }

    @Test
    fun `each team's star is its school's, as the game's broadcasts name it, and none for a school no broadcast names`() {
        val away = checkNotNull(oklahoma.away)
        assertEquals("Oklahoma", schoolOf(oklahoma, oklahoma.home)?.name)
        assertEquals("Michigan", schoolOf(oklahoma, away)?.name)
        // With no crew of Michigan's linked, nothing names Michigan's school.
        assertNull(schoolOf(oklahoma.copy(crews = emptyList()), away))
    }

    private fun linkedItems(): List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-linked.json")).readText())
}
