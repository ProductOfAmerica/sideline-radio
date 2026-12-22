package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.api.Source
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogFetchesTest {

    private var reading = Instant.parse("2026-12-14T18:00:00Z")
    private val chicago = TimeZone.of("America/Chicago")
    private val clock = object : Clock {
        override fun now(): Instant = reading

        override fun zone(): TimeZone = chicago
    }

    @Test
    fun `a need is asked of the content source, and returns once its answer is in the catalog`() = runTest {
        val source = Answers()
        source.todays += { listOf(item("8541-live")) }
        val core = core(source)
        val met = core.need(CatalogList.Today)
        assertEquals(listOf("today at $reading in $chicago"), source.asked)
        assertEquals(Load.Loaded(listOf(item("8541-live")), LastRefresh.Ok), met.catalog.today.load)
        assertEquals("fresh: asked once", met.catalog.today, core.need(CatalogList.Today).catalog.today)
        assertEquals(1, source.asked.size)
    }

    @Test
    fun `the starred teams' week is asked about the teams the step names, and stands for the week after the day it was asked on, or until its cut`() = runTest {
        val source = Answers()
        val core = core(source)
        core.post(CoreEvent.SwitchesRead(Switches(scores = true, tipOffReminders = true)))
        core.post(CoreEvent.StarsRead(setOf("oas-2", "oas-1")))
        val whole = core.need(CatalogList.Starred).catalog.starred.load as Load.Loaded
        assertEquals(listOf("the week of [oas-1, oas-2] at $reading in $chicago"), source.asked)
        // Midnight in Chicago after 2026-12-14T18:00Z, and seven days after.
        assertEquals(StarredWeek(teams = listOf("oas-1", "oas-2"), from = Instant.parse("2026-12-15T06:00:00Z"), until = Instant.parse("2026-12-22T06:00:00Z"), items = listOf(ContentItem(contentUid = "starred", type = "av", publishDate = reading.plus(86_400.seconds)))), whole.value)
        source.shared.cut = Instant.parse("2026-12-18T00:00:00Z")
        val cut = core.refresh(CatalogList.Starred).catalog.starred.load as Load.Loaded
        assertEquals(Instant.parse("2026-12-18T00:00:00Z"), cut.value.until)
    }

    @Test
    fun `a failure comes back as the words a failed list shows`() = runTest {
        val source = Answers()
        source.todays += { throw UnknownHostException("orange-content-api-staging.sidearmsports.com") }
        assertEquals(Load.Failed("No internet connection"), core(source).need(CatalogList.Today).catalog.today.load)
    }

    @Test
    fun `a refresh revalidates, cancels the request it replaces, and returns once its own answer is in`() = runTest {
        val source = Answers()
        val first = CompletableDeferred<List<ContentItem>>()
        val firstGone = CompletableDeferred<Unit>()
        source.todays += {
            try {
                first.await()
            } finally {
                firstGone.complete(Unit)
            }
        }
        source.todays += { listOf(item("refreshed")) }
        val core = core(source)
        core.post(CatalogEvent.Needed(CatalogList.Today))
        runCurrent()
        val refreshed = async { core.refresh(CatalogList.Today) }
        runCurrent()
        assertTrue("the first request is cancelled", firstGone.isCompleted)
        assertTrue(refreshed.isCompleted)
        assertEquals(listOf("today at $reading in $chicago", "today, revalidated, at $reading in $chicago"), source.asked)
        assertEquals(Load.Loaded(listOf(item("refreshed")), LastRefresh.Ok), refreshed.await().catalog.today.load)
        assertFalse(core.state.value.catalog.today.asking.underWay)
    }

    @Test
    fun `a screen's list is needed as it comes on screen, and again as the date changes`() = runTest {
        val source = Answers()
        source.todays += { listOf(item("today")) }
        source.todays += { listOf(item("tomorrow")) }
        val core = core(source)
        backgroundScope.launch { core.needAsDaysPass { listOf(CatalogList.Today) } }
        runCurrent()
        assertEquals(1, source.asked.size)

        // Past midnight in Chicago; any event reads the clock again.
        reading += 12.hours
        core.post(CoreEvent.Attached(Host.Screen))
        runCurrent()

        assertEquals("today at $reading in $chicago", source.asked.last())
        assertEquals(2, source.asked.size)
    }

    @Test
    fun `a surface that reads today without asking waits for the copy kept on this device`() = runTest {
        val core = core(Answers())
        val read = async { core.restored() }
        runCurrent()
        assertFalse(read.isCompleted)
        val kept = KeptToday(listOf(item("kept")), savedAt = reading.minus(60.seconds))
        core.post(CoreEvent.SnapshotRead(Snapshot(kept)))
        runCurrent()
        assertEquals(listOf(item("kept")), read.await().todayListed(reading))
    }

    private fun item(id: String) = ContentItem(contentUid = id, type = "av", publishDate = reading)

    /** A core whose fetch steps [CatalogFetches] carries out through [source], with a screen attached. */
    private fun TestScope.core(source: ContentSource, scope: CoroutineScope = backgroundScope): Core {
        lateinit var core: Core
        val fetches = CatalogFetches(source, LatestWins(scope), clock, post = { event -> core.post(event) })
        core = Core(clock, scope) { step ->
            when (step) {
                is CoreStep.FetchList -> fetches.perform(step)
                is CoreStep.WakeAt, is CoreStep.Persist, is CoreStep.Play, is CoreStep.Remind, is ScoreStep, is WidgetStep, is ScoreCardStep -> Unit
            }
        }
        core.post(CoreEvent.Attached(Host.Screen))
        return core
    }

    /** Answers each request for today with the next of [todays], in the order asked, and logs each request as it starts. */
    private class Answers(private val revalidates: Boolean = false, val shared: Shared = Shared()) : ContentSource {
        val asked: List<String> get() = shared.asked
        val todays: ArrayDeque<suspend () -> List<ContentItem>> get() = shared.todays

        override val revalidating: ContentSource by lazy { Answers(revalidates = true, shared) }

        override suspend fun today(now: Instant, zone: TimeZone): List<ContentItem> {
            shared.asked += if (revalidates) "today, revalidated, at $now in $zone" else "today at $now in $zone"
            return shared.todays.removeFirst()()
        }

        override suspend fun week(now: Instant, zone: TimeZone): Scheduled = error("not asked")

        override suspend fun sources(): List<Source> = error("not asked")

        override suspend fun starredWeek(now: Instant, zone: TimeZone, teams: List<String>): Scheduled {
            shared.asked += "the week of $teams at $now in $zone"
            return Scheduled(listOf(ContentItem(contentUid = "starred", type = "av", publishDate = now.plus(86_400.seconds))), listedUntil = shared.cut)
        }

        class Shared {
            val asked = mutableListOf<String>()
            val todays = ArrayDeque<suspend () -> List<ContentItem>>()

            /** Where the starred teams' week is cut, or null for a whole one. */
            var cut: Instant? = null
        }
    }
}
