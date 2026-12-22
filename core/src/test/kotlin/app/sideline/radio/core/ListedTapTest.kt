package app.sideline.radio.core

import app.sideline.radio.core.CoreEvent.Attached
import app.sideline.radio.core.PlayEvent.Asked
import app.sideline.radio.core.PlayEvent.Resolved
import app.sideline.radio.core.SurfaceEvent.Lists
import app.sideline.radio.data.api.Alternate
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.DateInfo
import app.sideline.radio.data.api.Game
import app.sideline.radio.data.api.Logo
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.api.Team
import app.sideline.radio.data.facts
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.Playable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

/** A tap on a screen hands its item on with the facts of the broadcast as a list the core holds has it, which name its teams. */
class ListedTapTest {

    private val now = Instant.parse("2026-12-12T19:00:00Z")
    private val game = ContentItem(
        contentUid = "okstate",
        type = "av",
        publishDate = Instant.parse("2026-12-12T18:30:00Z"),
        expireDate = Instant.parse("2026-12-13T00:00:00Z"),
        isLive = true,
        sources = listOf(Source(sourceUid = "oas-okstate", name = "Oklahoma State", logo = Logo("https://example.com/okstate.png"))),
        game = Game(sportGlobalShortname = "mbball", opponent = Team(name = "Toledo", logo = "https://example.com/toledo.png"), dateInfo = DateInfo(startDateTime = Instant.parse("2026-12-12T19:30:00Z"))),
    )

    /** The game's Spanish call, linked to it, which opened twenty minutes before the game's own. */
    private val spanish = Alternate(contentUid = "okstate-es", title = "Spanish", publishDate = Instant.parse("2026-12-12T18:10:00Z"), expireDate = game.expireDate, isLive = true)
    private val withCrews = game.copy(alternates = listOf(Alternate(contentUid = game.contentUid, publishDate = game.publishDate, expireDate = game.expireDate, isLive = true), spanish))

    @Test
    fun `an item of the catalog's list is picked with its teams`() {
        val picked = stateAt(now, catalog = today(game)).tapping(loaded("okstate"))
        assertEquals("Toledo", picked.facts.away?.name)
        assertEquals("https://example.com/okstate.png", picked.facts.home.logoUrl)
        assertEquals("the item itself is as tapped", loaded("okstate"), picked.item)
    }

    @Test
    fun `an item only a surface lists is picked with its teams, as a team page's day and a search's results are`() {
        val own = stateAt(now).listing(Listed.Own(listOf(game))).tapping(loaded("okstate"))
        assertEquals("Toledo", own.facts.away?.name)
        val found = stateAt(now).listing(Listed.Found(listOf(game))).tapping(loaded("okstate"))
        assertEquals("Toledo", found.facts.away?.name)
    }

    @Test
    fun `a search's result finds its school's logo in today's list, as its row does`() {
        // The source names its school and has no logo; today's list holds a game against that school, which has one.
        val bare = game.copy(sources = listOf(Source(sourceUid = "oas-okstate", name = "Oklahoma State", globalSchoolId = 70)))
        val against = game.copy(contentUid = "other", sources = emptyList(), game = Game(opponent = Team(name = "Oklahoma State", logo = "https://example.com/okstate.png", globalId = 70)))
        val picked = stateAt(now, catalog = today(against)).listing(Listed.Found(listOf(bare))).tapping(loaded("okstate"))
        assertEquals("https://example.com/okstate.png", picked.facts.home.logoUrl)
    }

    @Test
    fun `a crew of a listed row is picked with the row's teams and its own status`() {
        val picked = stateAt(now, catalog = today(withCrews)).tapping(loaded("okstate-es"))
        assertEquals("the row's id, so its teams keep their sides", "okstate", picked.facts.id)
        assertEquals("Toledo", picked.facts.away?.name)
        assertEquals(spanish.publishDate, picked.facts.statusFacts.window.opens)
        assertEquals("okstate-es", picked.item.id)
    }

    @Test
    fun `an item no list holds keeps its own facts, which name no teams`() {
        val picked = stateAt(now, catalog = today(game)).tapping(loaded("elsewhere"))
        assertEquals(loaded("elsewhere").picked(), picked)
        assertNull(picked.facts.away)
    }

    @Test
    fun `facts that name teams already, and a session's pick, are handed on as they are`() {
        val full = Picked(loaded("okstate"), game.copy(title = "As the widget read it").facts())
        val state = stateAt(now, catalog = today(game))
        assertEquals(full, state.turns(Attached(Host.Screen), Asked(1, PlayFrom.App, full)).picked)
        val session = state.turns(Asked(1, PlayFrom.Session), Resolved(1, loaded("okstate").picked()))
        assertEquals(loaded("okstate").picked(), session.picked)
    }

    private fun today(vararg items: ContentItem) = Catalog(today = Listing(load = Load.Loaded(items.toList(), LastRefresh.Ok), asOf = now))

    private fun CoreState.listing(listed: Listed): CoreState = turns(Lists(1, listed))

    private fun CoreState.tapping(item: Playable): Picked = checkNotNull(turns(Attached(Host.Screen), Asked(1, PlayFrom.App, item.picked())).picked)

    private fun CoreState.turns(vararg events: CoreEvent): CoreState = events.fold(this) { state, event -> reduce(state, event, state.now).state }
}
