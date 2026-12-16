package app.sideline.radio.playback

import app.sideline.radio.core.Catalog
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.ListenerChoices
import app.sideline.radio.core.Listing
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.NowPlaying.Status
import app.sideline.radio.core.Picked
import app.sideline.radio.core.Switches
import app.sideline.radio.core.nowPlaying
import app.sideline.radio.core.picked
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.GameResult
import app.sideline.radio.data.facts
import app.sideline.radio.data.playableAt
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.OK_STATE
import app.sideline.radio.data.scores.Phase
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.liveList
import app.sideline.radio.data.scores.okState
import app.sideline.radio.data.scores.okStateGame
import app.sideline.radio.data.scores.topicsOf
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.LiveEdge
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.Playable
import app.sideline.radio.ui.player.MainAction
import app.sideline.radio.ui.player.explanation
import app.sideline.radio.ui.player.isOnAir
import app.sideline.radio.ui.player.mainAction
import app.sideline.radio.ui.player.statusLine
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

/**
 * The status of what is playing as the core's selector gives it: the player's own, with a broadcast's phase as [app.sideline.radio.data.present]
 * shows its row at the core's time, from the catalog's facts or, for an item the catalog does not hold, the item's own.
 */
class PlayingStatusTest {

    // Oklahoma State's broadcast opens at 18:30Z for its 19:30Z game with Oklahoma, whose broadcast, its one crew,
    // opens at 19:00Z.
    private val start = Instant.parse("2026-12-12T19:30:00Z")
    private val okStateItem = loaded(OK_STATE, isLive = true)
    private val oklahoma = "oklahoma:allaccess-Live-2585"
    private val over = GameResult(teamScore = "70", opponentScore = "65", status = "W")

    /** Today's list as the catalog holds it. */
    private val today = liveList()

    @Test
    fun `a broadcast playing before its game's start is in its pregame, and on air from the start`() {
        assertEquals(Status.Pregame, status(okStateItem, now = Instant.parse("2026-12-12T19:29:59Z")))
        assertEquals(Status.Playing, status(okStateItem, now = start))
    }

    @Test
    fun `a broadcast with no game start is on air as soon as it plays`() {
        val noStart = today.withOkState { item -> item.copy(game = item.game?.copy(dateInfo = null)) }
        assertEquals(Status.Playing, status(okStateItem, now = Instant.parse("2026-12-12T18:30:00Z"), today = noStart))
    }

    @Test
    fun `a broadcast picked once its game was over plays its postgame, not on air`() {
        assertEquals(Status.Postgame, status(okStateItem, now = Instant.parse("2026-12-12T21:30:00Z"), today = today.withResult(over)))
    }

    @Test
    fun `a game that ends while it plays turns to its postgame, as its row does`() {
        val later = Instant.parse("2026-12-12T21:30:00Z")
        assertEquals(Status.Playing, status(okStateItem, now = later))
        assertEquals(Status.Postgame, status(okStateItem, now = later, today = today.withResult(over)))
        assertEquals("by the feed's final", Status.Postgame, status(okStateItem, now = later, board = feed(Phase.Post)))
    }

    @Test
    fun `with scores off the feed decides nothing, as for the row`() {
        val later = Instant.parse("2026-12-12T21:30:00Z")
        assertEquals(Status.Playing, status(okStateItem, now = later, board = feed(Phase.Post), scores = false))
        assertEquals("Varsity Network's result still counts", Status.Postgame, status(okStateItem, now = later, today = today.withResult(over), scores = false))
    }

    @Test
    fun `a crew of a row the catalog holds plays in the phase of the row's game, though not listed itself`() {
        val crewOnly = today.filter { item -> item.contentUid != oklahoma }
        val crew = loaded(oklahoma, isLive = true)
        assertEquals(Status.Pregame, status(crew, now = Instant.parse("2026-12-12T19:15:00Z"), today = crewOnly))
        assertEquals(Status.Playing, status(crew, now = start, today = crewOnly))
        assertEquals(Status.Postgame, status(crew, now = start, today = crewOnly.withResult(over)))
    }

    @Test
    fun `an item the catalog does not hold plays as its own facts tell, which know no game start or result`() {
        val before = Instant.parse("2026-12-12T19:00:00Z")
        val episode = loaded("ep-77")
        assertEquals(Status.Playing, status(episode, now = before))
        assertEquals(null, shown(episode, now = before).statusLine())
        // As with no game start: on air from when it plays.
        val broadcast = loaded("search-live", isLive = true)
        assertEquals(Status.Playing, status(broadcast, now = before))
        assertEquals(Status.NotOnAir, status(broadcast, Status.NotOnAir, now = before))
        // Its game's feed key lets the feed decide, as for a row.
        val keyed = broadcast.copy(feedKey = okState(start).feedKey)
        assertEquals(Status.Pregame, status(keyed, now = start, board = feed(Phase.Pre)))
        assertEquals(Status.Postgame, status(keyed, now = start, board = feed(Phase.Post)))
        assertEquals(Status.NoLongerOnAir, status(keyed, Status.NotOnAir, now = start, board = feed(Phase.Post)))
    }

    @Test
    fun `an item the catalog does not hold plays in the phase of the facts it was picked with`() {
        // Found in a list the catalog does not hold, as a reminder's or a team page's broadcast is.
        val listed = today.single { item -> item.contentUid == OK_STATE }
        val final = listed.copy(game = listed.game?.copy(result = over))
        val pregame = Instant.parse("2026-12-12T19:00:00Z")
        val later = Instant.parse("2026-12-12T21:30:00Z")
        fun pickedAt(item: ContentItem, now: Instant) = item.facts().let { facts -> Picked(checkNotNull(present(facts, now, TimeZone.UTC, Board(), scoresOn = true).playableAt(now)), facts) }
        assertEquals(Status.Pregame, status(okStateItem, now = pregame, today = emptyList(), picked = pickedAt(listed, pregame)))
        assertEquals(Status.Playing, status(okStateItem, now = start, today = emptyList(), picked = pickedAt(listed, pregame)))
        assertEquals(Status.Postgame, status(okStateItem, now = later, today = emptyList(), picked = pickedAt(final, later)))
        assertEquals(Status.NoLongerOnAir, status(okStateItem, Status.NotOnAir, now = later, today = emptyList(), picked = pickedAt(final, later)))
        // A tap has only its row: the start and the game's end it showed stand in for the facts.
        val tapped = present(listed.facts(), pregame, TimeZone.UTC, Board(), scoresOn = true).playableAt(pregame)
        assertEquals(Status.Pregame, status(okStateItem, now = pregame, today = emptyList(), picked = checkNotNull(tapped).picked()))
        val tappedOver = present(final.facts(), later, TimeZone.UTC, Board(), scoresOn = true).playableAt(later)
        assertEquals(Status.Postgame, status(okStateItem, now = later, today = emptyList(), picked = checkNotNull(tappedOver).picked()))
        // The facts of another item are not read.
        assertEquals(Status.Playing, status(okStateItem, now = pregame, today = emptyList(), picked = loaded("another", isLive = true).picked()))
    }

    @Test
    fun `given up as not on air, a broadcast whose game is over is no longer on air`() {
        val later = Instant.parse("2026-12-12T21:30:00Z")
        assertEquals(Status.NotOnAir, status(okStateItem, Status.NotOnAir, now = Instant.parse("2026-12-12T19:00:00Z")))
        assertEquals(Status.NotOnAir, status(okStateItem, Status.NotOnAir, now = later))
        assertEquals(Status.NoLongerOnAir, status(okStateItem, Status.NotOnAir, now = later, today = today.withResult(over)))
    }

    @Test
    fun `any other status is the player's own, in every phase, and no phase changes what the main button does`() {
        val phases = listOf(
            Instant.parse("2026-12-12T19:00:00Z") to today,
            start to today,
            start to today.withResult(over),
            start to emptyList(),
        )
        for (reported in Status.entries) assertMainButtonIgnoresPhase(reported, phases)
    }

    @Test
    fun `each phase shows what the player's status table has for it`() {
        val pregame = Instant.parse("2026-12-12T19:00:00Z")
        val final = today.withResult(over)
        fun shownAt(item: Playable, reported: Status, now: Instant, listed: List<ContentItem> = today, edge: LiveEdge = LiveEdge.Unknown) = shown(item, reported, now, listed, edge).let { player -> Shown(player.statusLine(), player.isOnAir(), player.mainAction(), player.explanation()) }
        assertEquals(Shown("Pregame", true, MainAction.Pause, null), shownAt(okStateItem, Status.Playing, pregame))
        for ((edge, shown) in listOf(LiveEdge.Unknown to Shown("On air", true, MainAction.Pause, null), LiveEdge.AtEdge to Shown("On air", true, MainAction.Pause, null), LiveEdge.Behind to Shown("Behind live", false, MainAction.Pause, null))) {
            assertEquals("on air, $edge", shown, shownAt(okStateItem, Status.Playing, start, edge = edge))
        }
        for ((edge, shown) in listOf(LiveEdge.Unknown to Shown("Postgame", false, MainAction.Pause, null), LiveEdge.AtEdge to Shown("Postgame", false, MainAction.Pause, null), LiveEdge.Behind to Shown("Behind live", false, MainAction.Pause, null))) {
            assertEquals("postgame, $edge", shown, shownAt(okStateItem, Status.Playing, start, final, edge))
        }
        assertEquals(Shown("Not on air yet", false, MainAction.Retry, "The station has not started this broadcast."), shownAt(okStateItem, Status.NotOnAir, pregame))
        assertEquals(Shown("No longer on air", false, MainAction.Retry, "This broadcast has ended."), shownAt(okStateItem, Status.NotOnAir, start, final))
        assertEquals("an episode", Shown(null, false, MainAction.Pause, null), shownAt(loaded("ep-77"), Status.Playing, start))
    }

    /** [item] as the core shows it at [now], the player reporting it in [reported] at [edge], with [today] as the catalog's list, [board], [scores] and what a play intent [picked]. */
    private fun shown(item: Playable, reported: Status = Status.Playing, now: Instant, today: List<ContentItem> = this.today, edge: LiveEdge = LiveEdge.Unknown, board: Board = Board(), scores: Boolean = true, picked: Picked? = null): NowPlaying = nowPlaying(
        CoreState(
            now = now,
            choices = ListenerChoices(stars = emptySet(), switches = Switches(scores = scores, tipOffReminders = false)),
            board = board,
            playing = NowPlaying(item, reported, liveEdge = edge),
            picked = picked,
            catalog = Catalog(today = Listing(Load.Loaded(today, LastRefresh.Ok), asOf = now)),
        ),
    )

    private fun status(item: Playable, reported: Status = Status.Playing, now: Instant, today: List<ContentItem> = this.today, board: Board = Board(), scores: Boolean = true, picked: Picked? = null): Status = shown(item, reported, now, today, board = board, scores = scores, picked = picked).status

    /** The live scores holding Oklahoma State's game in [phase], their topic current. */
    private fun feed(phase: Phase) = Board(mapOf(topicsOf("mbball").single() to TopicState.Current(listOf(okStateGame().copy(phase = phase)))))

    private fun List<ContentItem>.withOkState(change: (ContentItem) -> ContentItem) = map { item -> if (item.contentUid == OK_STATE) change(item) else item }

    /** With Varsity Network's [result] posted for the game of Oklahoma State and its crew. */
    private fun List<ContentItem>.withResult(result: GameResult) = map { item -> if (item.contentUid == OK_STATE || item.contentUid == oklahoma) item.copy(game = item.game?.copy(result = result)) else item }

    private fun assertMainButtonIgnoresPhase(reported: Status, phases: List<Pair<Instant, List<ContentItem>>>) {
        for ((now, listed) in phases) {
            val playing = NowPlaying(okStateItem, reported)
            val shown = shown(okStateItem, reported, now, listed)
            assertEquals("$reported at $now", playing.mainAction(), shown.mainAction())
            when (reported) {
                Status.Playing, Status.Pregame, Status.Postgame, Status.NotOnAir, Status.NoLongerOnAir -> Unit
                Status.Idle, Status.Loading, Status.Paused, Status.Ended, Status.Failed -> assertEquals("$reported at $now", reported, shown.status)
            }
        }
    }

    /** The status line, whether it takes the on-air green, the main button, and the line of explanation. */
    private data class Shown(val line: String?, val green: Boolean, val action: MainAction, val explanation: String?)
}
