package app.sideline.radio.ui.player

import app.sideline.radio.core.CoreState
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.Picked
import app.sideline.radio.core.picked
import app.sideline.radio.core.stateAt
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.ReplayTeam
import app.sideline.radio.data.Side
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.GameResult
import app.sideline.radio.data.facts
import app.sideline.radio.playback.loaded
import app.sideline.radio.rules.Playable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.time.Instant

/** What the card and the page know of what plays before its record comes, and which record it then fetches. */
class PickedPageTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val items: List<ContentItem> = json.decodeFromString(checkNotNull(javaClass.getResource("/content-live-linked.json")).readText())
    private val now = Instant.parse("2026-12-05T19:05:00Z")

    // Oklahoma's game links Oklahoma's Spanish call and Michigan's, which names Michigan as its home side.
    private val oklahoma = items[3]
    private val michigan = items[4]
    private val other = items[6]

    private val oklahomaPick = pickOf(oklahoma)

    /** A crew switch's pick: made of Michigan's own record, whose sides are the other way round. */
    private val michiganPick = pickOf(michigan)
    private val otherPick = pickOf(other)

    @Test
    fun `the pick is kept while the player still reports the item it covers, and gives way once it reports another`() {
        // The state has the next item's pick a moment before the player reports the item.
        assertSame(oklahomaPick, playing(oklahomaPick.item, picked = otherPick).loadedPick(oklahomaPick))
        assertSame(otherPick, playing(otherPick.item, picked = otherPick).loadedPick(oklahomaPick))
        // A pick with no teams is kept through that moment too.
        val bare = loaded("bare").picked()
        assertSame(bare, playing(bare.item, picked = otherPick).loadedPick(bare))
    }

    @Test
    fun `another crew of the game keeps the order its teams were shown in`() {
        assertSame(oklahomaPick, playing(michiganPick.item, picked = michiganPick).loadedPick(oklahomaPick))
        // With no teams shown yet, as at a new activity, the crew's own pick stands.
        assertSame(michiganPick, playing(michiganPick.item, picked = michiganPick).loadedPick(null))
    }

    @Test
    fun `with nothing loaded the last pick stays, for the card that is leaving`() {
        assertSame(oklahomaPick, stateAt(now).loadedPick(oklahomaPick))
        assertNull(stateAt(now).loadedPick(null))
    }

    @Test
    fun `the picked page is the game as the pick has it, with its crews in the switch's order`() {
        val page = checkNotNull(playing(oklahomaPick.item, picked = oklahomaPick).pickedPage(oklahomaPick))
        assertEquals(oklahomaPick.item.id, page.mediaId)
        val row = (page.details as PlayerDetails.Broadcast).row
        assertEquals("Michigan", row.away?.name)
        assertEquals(crewOrder(row), page.crewOrder)
        // A crew of it shows the same page.
        assertEquals(page.copy(mediaId = michigan.contentUid), playing(michiganPick.item, picked = michiganPick).pickedPage(oklahomaPick))
    }

    @Test
    fun `the picked page has no score with scores off, and there is none for a pick with no teams`() {
        val over = oklahoma.copy(game = oklahoma.game?.copy(result = GameResult(teamScore = "70", opponentScore = "65", status = "W")))
        val pick = pickOf(over)
        fun homeScore(scores: Boolean) = (playing(pick.item, picked = pick, scores = scores).pickedPage(pick)?.details as PlayerDetails.Broadcast).row.home.score
        assertEquals("70", homeScore(scores = true))
        assertNull(homeScore(scores = false))

        val bare = loaded("bare").picked()
        assertNull(playing(bare.item, picked = bare).pickedPage(bare))
        // A pick that is not of what plays says nothing of it.
        assertNull(playing(otherPick.item, picked = otherPick).pickedPage(oklahomaPick))
    }

    @Test
    fun `the record fetched for a crew of the picked game is its row's`() {
        assertEquals(oklahoma.contentUid, oklahomaPick.recordId(michigan.contentUid))
        assertEquals(oklahoma.contentUid, oklahomaPick.recordId(oklahoma.contentUid))
        assertEquals(other.contentUid, oklahomaPick.recordId(other.contentUid))
        assertEquals("anything", null.recordId("anything"))
    }

    @Test
    fun `the record replaces the picked page once it describes what plays, keeping the logos the card drew`() {
        val state = playing(oklahomaPick.item, picked = oklahomaPick)
        val picked = checkNotNull(state.pickedPage(oklahomaPick))
        val row = (picked.details as PlayerDetails.Broadcast).row
        val away = checkNotNull(row.away)
        // Fetched by itself, the record found no logo for the away side and says so.
        val record = PlayerPageState.Loaded(picked.mediaId, PlayerDetails.Broadcast(row.copy(away = away.copy(logoUrl = null), title = "as fetched")), picked.crewOrder)
        val named = namedTeams(oklahomaPick, state.playing)

        val shown = record.orPicked(picked.mediaId, picked, named) as PlayerPageState.Loaded
        val fetched = (shown.details as PlayerDetails.Broadcast).row
        assertEquals("as fetched", fetched.title)
        assertEquals(away.logoUrl, fetched.away?.logoUrl)

        assertSame(picked, PlayerPageState.Loading.orPicked(picked.mediaId, picked, named))
        assertSame(picked, PlayerPageState.Failed.orPicked(picked.mediaId, picked, named))
        // A record of another item stands for nothing, and a picked page only for what it was made for.
        assertSame(picked, record.copy(mediaId = other.contentUid, crewOrder = emptyList()).orPicked(picked.mediaId, picked, named))
        assertSame(PlayerPageState.Failed, PlayerPageState.Failed.orPicked(other.contentUid, picked, named))
        assertSame(PlayerPageState.Loading, PlayerPageState.Loading.orPicked(picked.mediaId, picked = null, named))
    }

    @Test
    fun `a replay the pick names no teams for has them from the listening history`() {
        val replay = ListenedItem.Replay(home = ReplayTeam(name = "Alabama", logoUrl = "alabama.png"), away = ReplayTeam(name = "Auburn", logoUrl = "auburn.png"), title = "Alabama v Auburn", sport = "Football")
        val item = loaded("replay", isLive = false).copy(description = replay)
        val player = NowPlaying(item)
        assertEquals(listOf(Side(name = "Alabama", logoUrl = "alabama.png", score = null), Side(name = "Auburn", logoUrl = "auburn.png", score = null)), namedTeams(item.picked(), player))
        assertEquals(PlayingArt.Teams(home = "alabama.png", away = "auburn.png"), heroArt(player, shown = null))
    }

    private fun pickOf(item: ContentItem): Picked {
        val facts = item.facts()
        return Picked(loaded(item.contentUid), facts)
    }

    private fun playing(item: Playable, picked: Picked, scores: Boolean = true): CoreState = stateAt(now, scores = scores).copy(playing = NowPlaying(item), picked = picked)
}
