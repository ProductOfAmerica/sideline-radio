package app.sideline.radio.core

import app.sideline.radio.core.CatalogEvent.Needed
import app.sideline.radio.core.CatalogEvent.Refresh
import app.sideline.radio.core.CatalogEvent.SchoolsFetched
import app.sideline.radio.core.CatalogEvent.StarredFetched
import app.sideline.radio.core.CatalogEvent.TodayFetched
import app.sideline.radio.core.CatalogEvent.WeekFetched
import app.sideline.radio.core.CoreEvent.Attached
import app.sideline.radio.core.CoreEvent.Detached
import app.sideline.radio.core.CoreEvent.PlayerChanged
import app.sideline.radio.core.CoreEvent.SnapshotRead
import app.sideline.radio.core.CoreEvent.StarsRead
import app.sideline.radio.core.CoreEvent.SwitchesRead
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.SocketEvent
import app.sideline.radio.reminders.Reminder
import app.sideline.radio.rules.LiveEdge
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class ReduceTest {

    private val start = CoreState(now = Instant.parse("2026-12-14T18:00:00Z"))

    /** One of each event that mirrors a component. */
    private val mirrored: List<CoreEvent> = listOf(
        StarsRead(setOf("8541", "8542")),
        SwitchesRead(Switches(scores = false, tipOffReminders = true)),
        PlayerChanged(NowPlaying(loaded("8541-live"), status = NowPlaying.Status.Loading)),
    )

    /** A need and a refresh of each list, which may ask for it. */
    private val asks: List<CoreEvent> = CatalogList.entries.flatMap { list -> listOf(Needed(list), Refresh(list)) }

    /** One of each event that asks for nothing: a snapshot read in or none, and answers and failures, latest or not. */
    private val taken: List<CoreEvent> = listOf(
        SnapshotRead(Snapshot(KeptToday(listOf(ContentItem(contentUid = "8541-live", type = "av", publishDate = start.now)), savedAt = start.now))),
        SnapshotRead(null),
        TodayFetched(1, LoadEvent.Arrived(emptyList())),
        TodayFetched(2, LoadEvent.LoadFailed("No internet connection")),
        WeekFetched(3, LoadEvent.Arrived(Scheduled(emptyList(), listedUntil = null))),
        SchoolsFetched(4, LoadEvent.LoadFailed("No internet connection")),
        StarredFetched(5, LoadEvent.Arrived(StarredWeek(listOf("8541"), from = start.now, until = start.now.plus(86_400.seconds), items = emptyList()))),
    )

    /** One of each event of the live scores', which with nothing wanted changes nothing: the network back, and a try's end, of none under way. */
    private val scored: List<CoreEvent> = listOf(ScoreEvent.NetworkReturned, ScoreEvent.OnAttempt(1, SocketEvent.Ended("closed by the server: 1001", start.now)))

    /** One of each event of the reminders', which may ask for lists: a refresh for each reason, and an alarm gone off. */
    private val reminding: List<CoreEvent> = listOf(ReminderEvent.ScheduledRead(setOf("8541-live")), ReminderEvent.ExactAlarms(allowed = false)) +
        ReminderRefresh.entries.map { why -> ReminderEvent.Asked(why) } +
        ReminderEvent.Fired(Reminder("8541-live", at = start.now, startsAt = start.now.plus(600.seconds), title = "8541", sport = null, sourceUids = listOf("8541")))

    /** One event of each kind, every host attached and detached again among them, so each is left as it was. */
    private val everyKind: List<CoreEvent> = mirrored + asks + taken + scored + reminding + Host.entries.flatMap { host -> listOf(Attached(host), Detached(host)) } + mirrored + asks + taken + scored + reminding

    @Test
    fun `each event is applied at the time the clock read for it`() {
        val read = start.now.plus(90.seconds)
        assertEquals(read, reduce(start, Attached(Host.Screen), read).state.now)
    }

    @Test
    fun `a host stays attached until each of its attaches has its detach, whatever the other hosts do`() {
        for (host in Host.entries) {
            val others = Host.entries - host
            val twice = start.then(Attached(host), *others.map(::Attached).toTypedArray(), Attached(host))
            val once = twice.then(Detached(host), *others.map(::Detached).toTypedArray())
            assertTrue("$host after one of two detaches", host in once.hosts)
            assertTrue("the others after $host's", others.none { other -> other in once.hosts })
            assertFalse("$host after both", host in once.then(Detached(host)).hosts)
        }
    }

    @Test
    fun `a host detached with none attached is a fault`() {
        for (host in Host.entries) {
            assertThrows(IllegalStateException::class.java) { reduce(start.then(Attached(host), Detached(host)), Detached(host), start.now) }
        }
    }

    @Test
    fun `the stars and the switches are unknown until their stores are read, then as read last`() {
        assertEquals(ListenerChoices(), start.choices)
        val switches = Switches(scores = true, tipOffReminders = false)
        val read = start.then(StarsRead(setOf("8541", "8542")), SwitchesRead(switches), StarsRead(emptySet()))
        assertEquals(ListenerChoices(stars = emptySet(), switches = switches), read.choices)
    }

    @Test
    fun `the board is the one the live scores' socket shows, made again only when it shows another, so that its readers share what it caches`() {
        val board = Board(cannotConnect = true)
        val shown = start.boardTurn(board, start.now.plus(1.seconds)).state
        assertEquals(board, shown.board)
        assertSame(shown.board, reduce(shown, ScoreEvent.NetworkReturned, shown.now.plus(1.seconds)).state.board)
    }

    @Test
    fun `what is playing is as the player reported last, and nothing before it reports`() {
        assertEquals(NowPlaying(), nowPlaying(start))
        val behind = NowPlaying(loaded("8541-live"), status = NowPlaying.Status.Playing, liveEdge = LiveEdge.Behind)
        assertEquals(behind, nowPlaying(start.then(PlayerChanged(NowPlaying(loaded("8541-live"), status = NowPlaying.Status.Loading)), PlayerChanged(behind))))
    }

    @Test
    fun `what is playing keeps the facts it was loaded with, whatever the catalog holds`() {
        val listed = ContentItem(contentUid = "8541-live", type = "av", publishDate = start.now, title = "Toledo at Kent State")
        val withToday = start.then(SnapshotRead(Snapshot(KeptToday(listOf(listed), savedAt = start.now))))
        assertEquals(listOf(listed), (withToday.catalog.today.load as Load.Loaded).value)
        // An episode the catalog does not hold, and a broadcast it holds under another title.
        for (item in listOf(loaded("ep-77", title = "Hoops Weekly", isLive = false), loaded("8541-live", title = "Kent State Radio"))) {
            val playing = NowPlaying(item, status = NowPlaying.Status.Playing)
            assertEquals(playing, nowPlaying(withToday.then(PlayerChanged(playing))))
        }
    }

    @Test
    fun `with no screen and no media service attached, no fetch is emitted but the daily job's of the starred teams' week`() {
        // The hosts that make no request through the core but the daily job's, in every combination, then every kind of event.
        for (attached in listOf(emptyList(), listOf(Host.GameTime), listOf(Host.DailyJob), listOf(Host.GameTime, Host.DailyJob))) {
            val turns = start.turns(attached.map(::Attached) + everyKind)
            val unattended = turns.filter { turn -> Host.Screen !in turn.state.hosts && Host.Playback !in turn.state.hosts }
            assertTrue("no turn without a screen or the media service, after $attached", unattended.isNotEmpty())
            unattended.forEach { turn -> assertFetchesOnlyForDailyJob(turn, attached) }
        }
    }

    @Test
    fun `the daily job alone asks for the starred teams' week, of the teams the reminders are for`() {
        val job = start.then(StarsRead(setOf("8542", "8541")), SwitchesRead(Switches(scores = true, tipOffReminders = true)), Attached(Host.DailyJob))
        val asked = reduce(job, Needed(CatalogList.Starred), job.now).steps
        assertEquals(listOf(CoreStep.FetchList(CatalogList.Starred, request = 1, revalidate = false, teams = listOf("8541", "8542"))), asked)
    }

    @Test
    fun `only a need or a refresh of a list, or the reminders, emits a step, whatever is attached`() {
        val quiet = everyKind - asks.toSet() - reminding.toSet()
        val turns = start.turns(Host.entries.map(::Attached) + quiet + Host.entries.map(::Detached) + quiet)
        assertEquals(emptyList<CoreStep>(), turns.flatMap(CoreTurn::steps))
    }

    private fun assertFetchesOnlyForDailyJob(turn: CoreTurn, attached: List<Host>) {
        val fetched = turn.steps.filterIsInstance<CoreStep.FetchList>().map(CoreStep.FetchList::list)
        val allowed = if (Host.DailyJob in turn.state.hosts) listOf(CatalogList.Starred) else emptyList()
        assertTrue("with $attached: $fetched", allowed.containsAll(fetched))
        assertEquals("with $attached", fetched.size, turn.steps.filterIsInstance<CoreStep.Fetch>().size)
    }

    /** The turns of [events] applied in order from this state, a second apart. */
    private fun CoreState.turns(events: List<CoreEvent>): List<CoreTurn> = events.runningFold(CoreTurn(this)) { turn, event -> reduce(turn.state, event, turn.state.now.plus(1.seconds)) }.drop(1)

    private fun CoreState.then(vararg events: CoreEvent): CoreState = turns(events.toList()).last().state
}
