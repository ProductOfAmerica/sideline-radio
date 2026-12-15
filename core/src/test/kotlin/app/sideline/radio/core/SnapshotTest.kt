package app.sideline.radio.core

import app.sideline.radio.core.CatalogEvent.Needed
import app.sideline.radio.core.CatalogEvent.Refresh
import app.sideline.radio.core.CatalogEvent.TodayFetched
import app.sideline.radio.core.CoreEvent.Attached
import app.sideline.radio.core.CoreEvent.Detached
import app.sideline.radio.core.CoreEvent.SnapshotRead
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedEvent
import app.sideline.radio.data.scores.FeedTeam
import app.sideline.radio.data.scores.LastSeen
import app.sideline.radio.data.scores.Phase
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The snapshot as the reducer reads it in and hands it on to be written. */
class SnapshotTest {

    private val start = CoreState(now = Instant.parse("2026-12-14T18:00:00Z"))
    private val onScreen = start.after(Attached(Host.Screen)).state

    private val ended = item("ended", expires = start.now.minus(1.seconds))
    private val onAir = item("on-air", expires = start.now.plus(3600.seconds))
    private val failed = LoadEvent.LoadFailed("No internet connection")

    private val CoreTurn.persisted: List<Snapshot> get() = steps.filterIsInstance<CoreStep.Persist>().map(CoreStep.Persist::snapshot)

    private val mens = "scoreboard-basketball-mens-college-basketball-50"
    private val hockey = "scoreboard-hockey-mens-college-hockey"

    @Test
    fun `a snapshot read in puts today's list in the catalog without what has ended, and is kept as read`() {
        val savedAt = start.now.minus(600.seconds)
        val snapshot = Snapshot(KeptToday(listOf(ended, onAir), savedAt))
        val restored = start.after(SnapshotRead(snapshot), later = Duration.ZERO)
        assertEquals(Listing(Load.Loaded(listOf(onAir), LastRefresh.Ok), asOf = savedAt), restored.state.catalog.today)
        assertTrue(restored.state.catalog.restored)
        assertEquals(snapshot, restored.state.snapshot)
        assertEquals("nothing written", emptyList<CoreStep>(), restored.steps)
        val again = restored.state.after(SnapshotRead(null))
        assertEquals("a second read changes nothing", restored.state.copy(now = again.state.now), again.state)
        assertEquals(emptyList<CoreStep>(), again.steps)
    }

    @Test
    fun `today's list kept more than twelve hours is not put in the catalog`() {
        val twelveHours = TODAY_KEPT_FOR_HOURS.toLong().hours
        val read = { savedAt: Instant -> start.after(SnapshotRead(Snapshot(KeptToday(listOf(onAir), savedAt))), later = Duration.ZERO).state.catalog }
        assertEquals(Load.Loaded(listOf(onAir), LastRefresh.Ok), read(start.now.minus(twelveHours)).today.load)
        val tooOld = read(start.now.minus(twelveHours).minus(1.milliseconds))
        assertEquals(Load.Loading, tooOld.today.load)
        assertTrue(tooOld.restored)
    }

    @Test
    fun `a snapshot that cannot be read, or of an older or newer version, reads as none`() {
        val written = snapshotText(Snapshot(KeptToday(listOf(onAir), start.now)))
        assertNotNull("as written", snapshotFrom(written))
        val versioned = "\"version\":$SNAPSHOT_VERSION"
        assertTrue(versioned in written)
        val unread = listOf(
            "",
            "[]",
            written.take(written.length / 2),
            written.replace(oldValue = versioned, newValue = "\"version\":${SNAPSHOT_VERSION - 1}"),
            written.replace(oldValue = versioned, newValue = "\"version\":${SNAPSHOT_VERSION + 1}"),
            written.replace(oldValue = "$versioned,", newValue = ""),
            written.replace(oldValue = start.now.toString(), newValue = "today"),
        )
        for (text in unread) assertNull(text, snapshotFrom(text))
        val none = start.after(SnapshotRead(snapshotFrom(written.replace(oldValue = versioned, newValue = "\"version\":0"))))
        assertEquals(Catalog(restored = true), none.state.catalog)
        assertEquals(Snapshot(), none.state.snapshot)
        assertEquals("nothing written", emptyList<CoreStep>(), none.steps)
    }

    @Test
    fun `an answer to today's request is written whole, as of when it was answered, and a newer one again`() {
        val asked = onScreen.then(SnapshotRead(null), Needed(CatalogList.Today))
        val answered = asked.after(answer(1, ended, onAir))
        val first = Snapshot(KeptToday(listOf(ended, onAir), answered.state.now))
        assertEquals(listOf(first), answered.persisted)
        assertEquals(first, answered.state.snapshot)
        val refreshed = answered.state.then(Refresh(CatalogList.Today)).after(answer(2, onAir))
        assertEquals(listOf(Snapshot(KeptToday(listOf(onAir), refreshed.state.now))), refreshed.persisted)
        assertEquals("an older answer landing late", emptyList<Snapshot>(), refreshed.state.after(answer(1, ended)).persisted)
    }

    @Test
    fun `the copy read in, failures and needs write nothing`() {
        val kept = Snapshot(KeptToday(listOf(ended, onAir), start.now.minus(600.seconds)))
        val events = listOf(SnapshotRead(kept), Needed(CatalogList.Today), TodayFetched(1, failed), Needed(CatalogList.Today), Refresh(CatalogList.Today), TodayFetched(3, failed))
        val turns = events.runningFold(CoreTurn(onScreen)) { turn, event -> turn.state.after(event) }
        assertEquals(emptyList<Snapshot>(), turns.flatMap { turn -> turn.persisted })
        assertEquals(kept, turns.last().state.snapshot)
    }

    @Test
    fun `nothing is written before the snapshot is read in, and an answer that came first is written once it is`() {
        val answered = onScreen.then(Needed(CatalogList.Today)).after(answer(1, onAir))
        assertEquals(emptyList<Snapshot>(), answered.persisted)
        val read = answered.state.after(SnapshotRead(Snapshot(KeptToday(listOf(ended), start.now.minus(600.seconds)))))
        assertEquals(Load.Loaded(listOf(onAir), LastRefresh.Ok), read.state.catalog.today.load)
        assertEquals(listOf(Snapshot(KeptToday(listOf(onAir), answered.state.now))), read.persisted)
    }

    @Test
    fun `a write needs no host attached`() {
        val asked = onScreen.then(SnapshotRead(null), Needed(CatalogList.Today), Detached(Host.Screen))
        val answered = asked.after(answer(1, onAir))
        assertEquals(listOf(Snapshot(KeptToday(listOf(onAir), answered.state.now))), answered.persisted)
    }

    @Test
    fun `the board's scores are written when a topic is followed or let go, or a game starts or ends, as they are then`() {
        val read = onScreen.then(SnapshotRead(null))
        val followed = read.afterBoard(mens to TopicState.Current(listOf(game(Phase.Pre, 0, "7:00 PM"))))
        assertEquals(listOf(Snapshot(scores = mapOf(mens to LastSeen(listOf(game(Phase.Pre, 0, "7:00 PM")), followed.state.now)))), followed.persisted)
        val started = followed.state.afterBoard(mens to TopicState.Current(listOf(game(Phase.In, 0, "1st 20:00"))))
        assertEquals(listOf(Snapshot(scores = mapOf(mens to LastSeen(listOf(game(Phase.In, 0, "1st 20:00")), started.state.now)))), started.persisted)
        val scored = started.state.afterBoard(mens to TopicState.Current(listOf(game(Phase.In, 2, "1st 19:30"))))
        val ticked = scored.state.afterBoard(mens to TopicState.Current(listOf(game(Phase.In, 2, "1st 19:00"))))
        assertEquals("a score, then the clock", emptyList<Snapshot>(), scored.persisted + ticked.persisted)
        val ended = ticked.state.afterBoard(mens to TopicState.Current(listOf(game(Phase.Post, 70, "Final"))))
        assertEquals(listOf(Snapshot(scores = mapOf(mens to LastSeen(listOf(game(Phase.Post, 70, "Final")), ended.state.now)))), ended.persisted)
        val last = LastSeen(listOf(game(Phase.Post, 70, "Final")), ended.state.now.plus(30.seconds))
        val letGo = ended.state.afterBoard(mens to TopicState.Stale(last))
        assertEquals(listOf(Snapshot(scores = mapOf(mens to last))), letGo.persisted)
    }

    @Test
    fun `a score not yet written is written with the next write, of today's list or the scores`() {
        val asked = onScreen.then(SnapshotRead(null), Needed(CatalogList.Today)).afterBoard(mens to TopicState.Current(listOf(game(Phase.In, 0, "1st 20:00")))).state
        val scored = asked.afterBoard(mens to TopicState.Current(listOf(game(Phase.In, 2, "1st 19:30"))))
        assertEquals(emptyList<Snapshot>(), scored.persisted)
        val answered = scored.state.after(answer(1, onAir))
        val now = answered.state.now
        assertEquals(listOf(Snapshot(KeptToday(listOf(onAir), now), mapOf(mens to LastSeen(listOf(game(Phase.In, 2, "1st 19:30")), now)))), answered.persisted)
    }

    @Test
    fun `scores read in stand for the topics the board holds none of`() {
        val hockeyLast = LastSeen(listOf(game(Phase.Post, 3, "Final")), start.now.minus(3600.seconds))
        val read = onScreen.then(SnapshotRead(Snapshot(scores = mapOf(hockey to hockeyLast))))
        assertEquals(mapOf(hockey to hockeyLast), read.snapshot?.scores)
        val followed = read.afterBoard(mens to TopicState.Current(listOf(game(Phase.Pre, 0, "7:00 PM"))))
        assertEquals(listOf(hockey, mens), followed.persisted.single().scores.keys.toList())
        assertEquals(hockeyLast, followed.persisted.single().scores[hockey])
        val gone = followed.state.afterBoard(hockey to TopicState.Waiting)
        assertEquals("a topic waiting keeps what was written, and the same scores are not written again", emptyList<Snapshot>(), gone.persisted)
        assertEquals(followed.state.snapshot, gone.state.snapshot)
    }

    private fun item(id: String, expires: Instant?) = ContentItem(contentUid = id, type = "av", publishDate = start.now.minus(7200.seconds), expireDate = expires)

    /** [event] applied [later] than this state's time. */
    private fun CoreState.after(event: CoreEvent, later: Duration = 1.seconds): CoreTurn = reduce(this, event, now.plus(later))

    private fun CoreState.then(vararg events: CoreEvent): CoreState = events.fold(this) { state, event -> state.after(event).state }

    private fun answer(request: Long, vararg items: ContentItem) = TodayFetched(request, LoadEvent.Arrived(items.toList()))

    /** Purdue's game with Indiana in [phase], at [score] to 0 and the clock at [clock]. */
    private fun game(phase: Phase, score: Int, clock: String) = FeedEvent(
        uid = "s:40~l:41~e:401",
        start = start.now,
        phase = phase,
        shortDetail = clock,
        teams = listOf(FeedTeam(id = "2509", location = "Purdue", shortDisplayName = "Purdue", abbreviation = "PUR", score = "$score"), FeedTeam(id = "84", location = "Indiana", shortDisplayName = "Indiana", abbreviation = "IU", score = "0")),
    )

    /** The turn, a second after this state's time, in which the core takes a board of [topics] from its live scores. */
    private fun CoreState.afterBoard(vararg topics: Pair<String, TopicState>): CoreTurn = boardTurn(Board(topics.toMap()), now.plus(1.seconds))
}
