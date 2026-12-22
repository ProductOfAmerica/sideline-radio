package app.sideline.radio

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.picked
import app.sideline.radio.core.stateAt
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.GameResult
import app.sideline.radio.data.facts
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.ShownBoard
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** What a widget row or a reminder does once its broadcast is looked up, online or from the saved schedule. */
class IntentBroadcastTest {

    private val schedule: List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-linked.json")).readText())
    private val rhodeIsland = schedule[1] // opens 2026-12-05T16:30Z, game at 17:00Z, ends 20:30Z
    private val beforeItOpens = Instant.parse("2026-12-05T15:00:00Z")
    private val inItsPregame = Instant.parse("2026-12-05T16:45:00Z")
    private val afterTheGame = Instant.parse("2026-12-05T19:30:00Z")
    private val newYork = TimeZone.of("America/New_York")

    @Test
    fun `offline, a broadcast in the saved schedule plays once it is open`() {
        val outcome = resolveIntentBroadcast(fetched = null, saved = schedule, contentUid = rhodeIsland.contentUid, now = inItsPregame, zone = newYork, board = ShownBoard())

        assertEquals(rhodeIsland.contentUid, (outcome as IntentBroadcastOutcome.Play).playable.id)
        // What its play intent hands the core, so its phase is known though the catalog may not hold it.
        assertEquals(rhodeIsland.facts(held = listOf(rhodeIsland) + schedule), outcome.facts)
    }

    @Test
    fun `offline, a broadcast in the saved schedule that has not opened says when it starts`() {
        val outcome = resolveIntentBroadcast(fetched = null, saved = schedule, contentUid = rhodeIsland.contentUid, now = beforeItOpens, zone = newYork, board = ShownBoard())

        val notice = checkNotNull((outcome as IntentBroadcastOutcome.ShowGame).notice)
        assertTrue(notice, notice.startsWith("Starts "))
    }

    @Test
    fun `a tap for what is loaded, or for another broadcast of its game, finds it loaded`() {
        val item = Playable(id = "home-crew", streamUrl = "https://example.com/a", title = null, subtitle = null, artworkUrl = null, isLive = true, description = null)
        val state = stateAt(inItsPregame).copy(playing = NowPlaying(item = item, status = NowPlaying.Status.Paused), picked = item.picked().let { it.copy(facts = it.facts.copy(id = "row")) })

        assertEquals("home-crew", state.loadedFor("home-crew")?.id)
        assertEquals("home-crew", state.loadedFor("row")?.id)
        assertNull(state.loadedFor("another-game"))
        // A pick left from an earlier item names nothing of what is loaded now.
        assertNull(state.copy(playing = NowPlaying(item = item.copy(id = "episode"))).loadedFor("row"))
        assertNull(stateAt(inItsPregame).loadedFor("home-crew"))
    }

    @Test
    fun `a Final row plays while its postgame has a stream, and shows its game once it has none`() {
        val game = checkNotNull(rhodeIsland.game)
        val over = rhodeIsland.copy(game = game.copy(result = GameResult(teamScore = "70", opponentScore = "68", status = "final")))

        val postgame = resolveIntentBroadcast(fetched = over, saved = emptyList(), contentUid = over.contentUid, now = afterTheGame, zone = newYork, board = ShownBoard())
        assertTrue("$postgame", postgame is IntentBroadcastOutcome.Play)

        val gone = resolveIntentBroadcast(fetched = over.copy(playbackFormats = emptyMap(), alternates = emptyList()), saved = emptyList(), contentUid = over.contentUid, now = afterTheGame, zone = newYork, board = ShownBoard())
        assertEquals(IntentBroadcastOutcome.ShowGame(notice = "Rhode Island and Providence, Final"), gone)
    }

    @Test
    fun `a score card shows the player for what is loaded and the game's sheet otherwise, and never plays`() {
        val item = Playable(id = "loaded", streamUrl = "https://example.com/a", title = null, subtitle = null, artworkUrl = null, isLive = true, description = null)
        val state = stateAt(inItsPregame).copy(playing = NowPlaying(item = item, status = NowPlaying.Status.Playing))

        assertEquals(Arrival.Player, state.arrivalFor(shownGame = "loaded", openPlayer = false))
        assertEquals(Arrival.Game("other", notice = null), state.arrivalFor(shownGame = "other", openPlayer = false))
    }

    @Test
    fun `the media card opens the player only while something is loaded`() {
        val item = Playable(id = "loaded", streamUrl = "https://example.com/a", title = null, subtitle = null, artworkUrl = null, isLive = true, description = null)

        assertEquals(Arrival.Player, stateAt(inItsPregame).copy(playing = NowPlaying(item = item)).arrivalFor(shownGame = null, openPlayer = true))
        assertNull(stateAt(inItsPregame).arrivalFor(shownGame = null, openPlayer = true))
        assertNull(stateAt(inItsPregame).arrivalFor(shownGame = null, openPlayer = false))
    }

    @Test
    fun `the record fetched wins over the saved one`() {
        // Saved when the broadcast was to open an hour later than it now does.
        val saved = schedule.map { if (it.contentUid == rhodeIsland.contentUid) it.copy(publishDate = Instant.parse("2026-12-05T17:30:00Z")) else it }

        val outcome = resolveIntentBroadcast(fetched = rhodeIsland, saved = saved, contentUid = rhodeIsland.contentUid, now = inItsPregame, zone = newYork, board = ShownBoard())

        assertTrue("$outcome", outcome is IntentBroadcastOutcome.Play)
    }

    @Test
    fun `offline, a broadcast in no saved list, as a reminder's often is, shows its game with nothing to say of it`() {
        assertEquals(
            IntentBroadcastOutcome.ShowGame(notice = null),
            resolveIntentBroadcast(fetched = null, saved = schedule, contentUid = "missing", now = inItsPregame, zone = newYork, board = ShownBoard()),
        )
        assertEquals(
            IntentBroadcastOutcome.ShowGame(notice = null),
            resolveIntentBroadcast(fetched = null, saved = emptyList(), contentUid = rhodeIsland.contentUid, now = inItsPregame, zone = newYork, board = ShownBoard()),
        )
    }
}
