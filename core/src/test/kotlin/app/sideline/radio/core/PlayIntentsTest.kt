package app.sideline.radio.core

import app.sideline.radio.core.CoreEvent.Attached
import app.sideline.radio.core.CoreEvent.Detached
import app.sideline.radio.core.CoreEvent.PlayerChanged
import app.sideline.radio.core.NowPlaying.Status
import app.sideline.radio.core.PlayEvent.Asked
import app.sideline.radio.core.PlayEvent.Resolved
import app.sideline.radio.core.PlayEvent.Started
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.DateInfo
import app.sideline.radio.data.api.Game
import app.sideline.radio.data.api.GameResult
import app.sideline.radio.data.facts
import app.sideline.radio.data.playableAt
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.rules.Playable
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** The play intent's rules, as the reducer applies them: which turn hands an item to the player, and with what facts. */
class PlayIntentsTest {

    private val start = stateAt(Instant.parse("2026-12-12T19:00:00Z"))
    private val tapped = loaded("8541-live").picked()
    private val other = loaded("8542-live").picked()

    /** The items these turns hand to the player through the screens' link, in order. */
    private val List<CoreTurn>.played: List<Playable> get() = flatMap { turn -> turn.steps.filterIsInstance<CoreStep.Play>().map(CoreStep.Play::item) }

    @Test
    fun `an intent from the app that resolves before a screen is attached waits for one`() {
        val turns = start.turns(Asked(1, PlayFrom.App), Attached(Host.Playback), Resolved(1, tapped), Attached(Host.Screen))
        assertEquals("before a screen", emptyList<Playable>(), turns.dropLast(1).played)
        assertEquals("once one attaches", listOf(tapped.item), turns.takeLast(1).played)
    }

    @Test
    fun `leaving the app, a screen's detach that is not a rotation drops an intent from it`() {
        val left = start.turns(Attached(Host.Screen), Asked(1, PlayFrom.App), Detached(Host.Screen), Attached(Host.Screen), Resolved(1, tapped))
        assertEquals(emptyList<Playable>(), left.played)
        // An activity's stop can come after the next one started: the app is left only once no screen is attached.
        val another = start.turns(Attached(Host.Screen), Attached(Host.Screen), Asked(1, PlayFrom.App), Detached(Host.Screen), Resolved(1, tapped))
        assertEquals("with another screen attached", listOf(tapped.item), another.played)
    }

    @Test
    fun `a rotation keeps an intent from the app, which plays once the new screen is attached`() {
        val inTheGap = start.turns(Attached(Host.Screen), Asked(1, PlayFrom.App), Detached(Host.Screen, rotating = true), Resolved(1, tapped), Attached(Host.Screen))
        assertEquals("resolved between the two screens", listOf(tapped.item), inTheGap.takeLast(1).played)
        assertEquals(listOf(tapped.item), inTheGap.played)
        val after = start.turns(Attached(Host.Screen), Asked(1, PlayFrom.App), Detached(Host.Screen, rotating = true), Attached(Host.Screen), Resolved(1, tapped))
        assertEquals("resolved after the new screen attached", listOf(tapped.item), after.played)
    }

    @Test
    fun `a newer intent replaces one still resolving, as audio the app starts does`() {
        val newer = start.turns(Attached(Host.Screen), Asked(1, PlayFrom.App), Asked(2, PlayFrom.App), Resolved(1, tapped), Resolved(2, other))
        assertEquals(listOf(other.item), newer.played)
        val resumed = start.turns(Attached(Host.Screen), Asked(1, PlayFrom.App), Started(2), Resolved(1, tapped))
        assertEquals("after a resume", emptyList<Playable>(), resumed.played)
        // Numbered when asked: one that reaches the core after a newer one has lost already.
        val late = start.turns(Attached(Host.Screen), Asked(2, PlayFrom.App, other), Asked(1, PlayFrom.App, tapped))
        assertEquals("asked before", listOf(other.item), late.played)
        // One sequence for the app and the session.
        val session = start.turns(Attached(Host.Screen), Asked(1, PlayFrom.Session), Asked(2, PlayFrom.App, other), Resolved(1, tapped)).last().state
        assertEquals("a session's, then the app's", other, session.picked)
        assertEquals(2L, session.intents.handedOn)
    }

    @Test
    fun `an intent from the session needs no screen, and the media service loads its item itself`() {
        for (attached in listOf(emptyList(), listOf(Host.Playback))) {
            val turns = start.turns(*attached.map(::Attached).toTypedArray(), Asked(1, PlayFrom.Session), Resolved(1, tapped))
            assertEquals("with $attached", 1L, turns.last().state.intents.handedOn)
            assertEquals("with $attached", tapped, turns.last().state.picked)
            assertEquals("no step through the screens' link, with $attached", emptyList<Playable>(), turns.played)
        }
        val left = start.turns(Attached(Host.Screen), Asked(1, PlayFrom.Session), Detached(Host.Screen), Resolved(1, tapped)).last().state
        assertEquals("leaving the app", 1L, left.intents.handedOn)
    }

    @Test
    fun `the item's facts are in the state of the turn that hands it to the player, so one the catalog does not hold plays in its phase`() {
        val opens = Instant.parse("2026-12-12T18:30:00Z")
        val gameStart = Instant.parse("2026-12-12T19:30:00Z")
        val broadcast = ContentItem(
            contentUid = "teams-only-live",
            type = "av",
            publishDate = opens,
            expireDate = Instant.parse("2026-12-12T22:00:00Z"),
            isLive = true,
            playbackFormats = mapOf("HLSDVR" to "https://example.com/teams-only.m3u8"),
            game = Game(sportGlobalShortname = "mbball", dateInfo = DateInfo(startDateTime = gameStart)),
        )
        fun pickedAt(item: ContentItem, now: Instant): Picked {
            val facts = item.facts()
            return Picked(checkNotNull(present(facts, now, TimeZone.UTC, Board(), scoresOn = true).playableAt(now)), facts)
        }

        fun Picked.reported(status: Status) = PlayerChanged(NowPlaying(item.carried(), status))

        val inPregame = pickedAt(broadcast, start.now)
        val handing = start.turns(Attached(Host.Screen), Asked(1, PlayFrom.App, inPregame)).last()
        assertEquals(listOf(CoreStep.Play(inPregame.item)), handing.steps)
        assertEquals(inPregame, handing.state.picked)
        val reported = handing.state.turns(inPregame.reported(Status.Playing)).last().state
        assertEquals(Status.Pregame, nowPlaying(reported).status)
        assertEquals("the core wakes at its game's start", gameStart, reported.wakeAt)
        assertEquals(Status.Playing, nowPlaying(reported.copy(now = gameStart)).status)

        val over = Instant.parse("2026-12-12T21:30:00Z")
        val final = broadcast.copy(game = broadcast.game?.copy(result = GameResult(teamScore = "70", opponentScore = "65", status = "W")))
        val inPostgame = pickedAt(final, over)
        val played = start.copy(now = over).turns(Attached(Host.Screen), Asked(1, PlayFrom.App, inPostgame), inPostgame.reported(Status.Playing)).last().state
        assertEquals(Status.Postgame, nowPlaying(played).status)
        assertEquals(Status.NoLongerOnAir, nowPlaying(played.turns(inPostgame.reported(Status.NotOnAir)).last().state).status)
    }

    @Test
    fun `the player reports an item with no facts, which it has from the intent that put it there, even once a newer intent wins`() {
        val live = loaded("8541-live").copy(endsAt = Instant.parse("2026-12-12T22:00:00Z"), color = ArgbColor(0xFF880000.toInt()), feedKey = FeedKey(sport = "mbball", start = Instant.parse("2026-12-12T19:30:00Z"), home = "Home", away = "Away"))
        val handed = start.turns(Attached(Host.Screen), Asked(1, PlayFrom.App, live.picked())).last().state
        assertEquals("before the player reports it", live, handed.loadedFacts(live.id))
        val reported = handed.turns(PlayerChanged(NowPlaying(live.carried(), Status.Playing))).last().state
        assertEquals(live, reported.playing.item)

        // A newer intent whose item never reaches the player, as when its command is dropped.
        val newer = reported.turns(Asked(2, PlayFrom.App, other), PlayerChanged(NowPlaying(live.carried(), Status.Paused))).last().state
        assertEquals(other, newer.picked)
        assertEquals("the loaded item's", live, newer.playing.item)
        assertEquals(live, newer.loadedFacts(live.id))
        assertEquals("the newer item's, before the player has it", other.item, newer.loadedFacts(other.item.id))

        val stranger = loaded("elsewhere").carried()
        assertNull("an item no intent put there", newer.loadedFacts(stranger.id))
        assertEquals("is as reported", stranger, newer.turns(PlayerChanged(NowPlaying(stranger, Status.Playing))).last().state.playing.item)
    }

    @Test
    fun `what was handed on ends with the media service`() {
        val handed = start.turns(Attached(Host.Playback), Attached(Host.Playback), Asked(1, PlayFrom.Session), Resolved(1, tapped), Detached(Host.Playback))
        assertEquals("while it still runs", tapped, handed.last().state.picked)
        assertNull(handed.last().state.turns(Detached(Host.Playback)).last().state.picked)
    }

    @Test
    fun `an intent from the session goes with the media service, whose end cuts its lookup off`() {
        val asked = start.turns(Attached(Host.Screen), Attached(Host.Playback), Asked(1, PlayFrom.Session)).last().state
        assertTrue("while it is looked up", asked.audioUnderWay)

        val left = asked.turns(Detached(Host.Playback)).last().state
        assertNull(left.intents.pending)
        assertFalse("nothing is under way that an update of the app would cut off", left.audioUnderWay)

        val another = asked.turns(Attached(Host.Playback), Detached(Host.Playback)).last().state
        assertEquals("while a media service still runs", 1L, another.intents.pending?.sequence)
        val tap = start.turns(Attached(Host.Screen), Attached(Host.Playback), Asked(1, PlayFrom.App), Detached(Host.Playback), Resolved(1, tapped))
        assertEquals("a tap's lookup is the app's own", listOf(tapped.item), tap.played)
    }

    /** As the player reports this item: its media item carries only its id, address and display text. */
    private fun Playable.carried(): Playable = copy(isLive = false, description = null, endsAt = null, startsAt = null, gameOver = false, color = null, feedKey = null)

    /** The turns of [events] applied in order from this state, at its time. */
    private fun CoreState.turns(vararg events: CoreEvent): List<CoreTurn> = events.toList().runningFold(CoreTurn(this)) { turn, event -> reduce(turn.state, event, turn.state.now) }.drop(1)
}
