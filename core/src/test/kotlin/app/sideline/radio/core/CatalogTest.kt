package app.sideline.radio.core

import app.sideline.radio.core.CatalogEvent.Needed
import app.sideline.radio.core.CatalogEvent.Refresh
import app.sideline.radio.core.CatalogEvent.SchoolsFetched
import app.sideline.radio.core.CatalogEvent.StarredFetched
import app.sideline.radio.core.CatalogEvent.TodayFetched
import app.sideline.radio.core.CatalogEvent.WeekFetched
import app.sideline.radio.core.CoreEvent.Attached
import app.sideline.radio.core.CoreEvent.Detached
import app.sideline.radio.core.CoreEvent.SnapshotRead
import app.sideline.radio.core.CoreEvent.StarsRead
import app.sideline.radio.core.CoreEvent.SwitchesRead
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.api.Source
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class CatalogTest {

    // Two teams starred, out of order, with the reminders on: the starred teams' week asks about them, sorted.
    private val start = CoreState(now = Instant.parse("2026-12-14T18:00:00Z"), choices = ListenerChoices(stars = setOf("oas-2", "oas-1"), switches = Switches(scores = true, tipOffReminders = true)))
    private val teams = listOf("oas-1", "oas-2")
    private val onScreen = start.after(Attached(Host.Screen)).state

    private val ended = item("ended", expires = start.now.minus(1.seconds))
    private val onAir = item("on-air", expires = start.now.plus(3600.seconds))
    private val untimed = item("untimed", expires = null)
    private val failed = LoadEvent.LoadFailed("No internet connection")

    @Test
    fun `a need asks for its list at once with a screen or the media service attached, and else once one attaches`() {
        for (list in CatalogList.entries) {
            for (host in listOf(Host.Screen, Host.Playback)) {
                assertEquals("$list, $host", fetch(list, 1), start.then(Attached(host)).after(Needed(list)).steps)
            }
            val waiting = start.then(Attached(Host.GameTime)).after(Needed(list))
            assertEquals(emptyList<CoreStep>(), waiting.steps)
            assertTrue(waiting.state.catalog[list].asking.waiting)
            val attached = waiting.state.after(Attached(Host.Playback))
            assertEquals(list.name, fetch(list, 1), attached.steps)
            assertFalse(attached.state.catalog[list].asking.waiting)
            assertEquals("asked once", emptyList<CoreStep>(), attached.state.then(Detached(Host.Playback)).after(Attached(Host.Screen)).steps)
        }
    }

    @Test
    fun `a need asks nothing while a request for its list is under way`() {
        for (list in CatalogList.entries) {
            val asked = onScreen.then(Needed(list))
            assertEquals(list.name, emptyList<CoreStep>(), asked.after(Needed(list)).steps)
            assertEquals(list.name, fetch(list, 2), asked.then(fetched(list, 1, failed)).after(Needed(list)).steps)
        }
    }

    @Test
    fun `an answer is fresh for a minute, and a need inside it asks nothing`() {
        for (list in CatalogList.entries) {
            val answered = onScreen.then(Needed(list), arrived(list))
            assertEquals(list.name, emptyList<CoreStep>(), answered.after(Needed(list), later = FRESH_FOR.minus(1.milliseconds)).steps)
            assertEquals(list.name, fetch(list, 2), answered.after(Needed(list), later = FRESH_FOR).steps)
        }
    }

    @Test
    fun `a list that failed, or whose refresh failed, is not fresh`() {
        for (list in CatalogList.entries) {
            assertEquals(list.name, fetch(list, 2), onScreen.then(Needed(list), fetched(list, 1, failed)).after(Needed(list)).steps)
            val refreshFailed = onScreen.then(Needed(list), arrived(list), Refresh(list), fetched(list, 2, failed))
            assertEquals(LastRefresh.Failed, (refreshFailed.catalog[list].load as Load.Loaded).lastRefresh)
            assertEquals(list.name, fetch(list, 3), refreshFailed.after(Needed(list)).steps)
        }
    }

    @Test
    fun `a list that could not load is owed one try after the network comes back`() {
        for (list in CatalogList.entries) {
            val failing = onScreen.then(Needed(list), fetched(list, 1, failed))
            assertFalse(list.name, failing.catalog.owesRetry(list))
            val back = failing.then(CatalogEvent.NetworkReturned)
            assertTrue(list.name, back.catalog.owesRetry(list))
            val tried = back.then(Refresh(list))
            assertFalse("asked since", tried.catalog.owesRetry(list))
            assertFalse("failed again", tried.then(fetched(list, 2, failed)).catalog.owesRetry(list))

            val underWay = onScreen.then(Needed(list), CatalogEvent.NetworkReturned, fetched(list, 1, failed))
            assertTrue("asked before the network came back", underWay.catalog.owesRetry(list))
            assertFalse("answered", onScreen.then(Needed(list), CatalogEvent.NetworkReturned, arrived(list)).catalog.owesRetry(list))
        }
    }

    @Test
    fun `a refresh asks the server again whatever the catalog holds, and a later request's answer wins over an earlier one`() {
        val answered = onScreen.then(Needed(CatalogList.Today), arrived(CatalogList.Today))
        val refreshing = answered.after(Refresh(CatalogList.Today))
        assertEquals(fetch(CatalogList.Today, 2, revalidate = true), refreshing.steps)
        val underWay = refreshing.state.after(Refresh(CatalogList.Today))
        assertEquals("a refresh under way is replaced", fetch(CatalogList.Today, 3, revalidate = true), underWay.steps)
        val newer = TodayFetched(3, LoadEvent.Arrived(listOf(untimed)))
        val older = TodayFetched(2, LoadEvent.Arrived(listOf(ended)))
        for (order in listOf(listOf(newer, older), listOf(older, newer))) {
            val today = underWay.state.then(*order.toTypedArray()).catalog.today
            assertEquals("$order", Load.Loaded(listOf(untimed), LastRefresh.Ok), today.load)
            assertEquals("$order", Asking(asked = 3, settled = 3, revalidating = true), today.asking)
        }
        assertTrue("an earlier answer leaves the later request under way", underWay.state.then(older).catalog.today.asking.underWay)
    }

    @Test
    fun `a refresh with neither a screen nor the media service attached asks nothing, but the daily job's of the starred teams' week`() {
        val gameTime = start.then(Attached(Host.GameTime), Attached(Host.DailyJob))
        for (list in CatalogList.entries - CatalogList.Starred) assertEquals(list.name, emptyList<CoreStep>(), gameTime.after(Refresh(list)).steps)
        assertEquals(fetch(CatalogList.Starred, 1, revalidate = true), gameTime.after(Refresh(CatalogList.Starred)).steps)
        assertEquals(emptyList<CoreStep>(), start.then(Attached(Host.GameTime)).after(Refresh(CatalogList.Starred)).steps)
    }

    @Test
    fun `the daily job asks for the starred teams' week at once, and leaves every other list waiting for a screen or the media service`() {
        val job = start.then(Attached(Host.DailyJob))
        assertEquals(fetch(CatalogList.Starred, 1), job.after(Needed(CatalogList.Starred)).steps)
        for (list in CatalogList.entries - CatalogList.Starred) {
            val waiting = job.after(Needed(list))
            assertEquals(list.name, emptyList<CoreStep>(), waiting.steps)
            assertTrue(list.name, waiting.state.catalog[list].asking.waiting)
            assertEquals(list.name, fetch(list, 1), waiting.state.after(Attached(Host.Screen)).steps)
        }
        val starredWaiting = start.then(Attached(Host.GameTime), Needed(CatalogList.Starred))
        assertEquals("a need of the starred teams' week waiting is asked once the daily job attaches", fetch(CatalogList.Starred, 1), starredWaiting.after(Attached(Host.DailyJob)).steps)
    }

    @Test
    fun `the starred teams' week of no team asks nothing, as it would be every team's`() {
        val none = listOf(ListenerChoices(stars = emptySet(), switches = Switches(scores = true, tipOffReminders = true)), ListenerChoices(stars = setOf("oas-1"), switches = Switches(scores = true, tipOffReminders = false)), ListenerChoices())
        for (choices in none) {
            val unstarred = onScreen.copy(choices = choices)
            assertEquals("$choices", emptyList<CoreStep>(), unstarred.after(Needed(CatalogList.Starred)).steps)
            assertEquals("$choices", emptyList<CoreStep>(), unstarred.after(Refresh(CatalogList.Starred)).steps)
            assertFalse("$choices", unstarred.then(Needed(CatalogList.Starred)).catalog.starred.asking.waiting)
        }
    }

    @Test
    fun `the starred teams' week is asked again once the teams change, though the last answer is fresh or a request is under way`() {
        val answered = onScreen.then(Needed(CatalogList.Starred), arrived(CatalogList.Starred))
        assertEquals("fresh, for the same teams", emptyList<CoreStep>(), answered.after(Needed(CatalogList.Starred)).steps)
        val third = listOf("oas-1", "oas-2", "oas-3")
        val moreStars = answered.then(StarsRead(setOf("oas-3", "oas-1", "oas-2")))
        assertEquals(fetch(CatalogList.Starred, 2, of = third), moreStars.after(Needed(CatalogList.Starred)).steps)
        val underWay = onScreen.then(Needed(CatalogList.Starred))
        assertEquals("under way, for the same teams", emptyList<CoreStep>(), underWay.after(Needed(CatalogList.Starred)).steps)
        val switchedOff = underWay.then(SwitchesRead(Switches(scores = true, tipOffReminders = false)), SwitchesRead(Switches(scores = true, tipOffReminders = true)))
        assertEquals("the same teams again", emptyList<CoreStep>(), switchedOff.after(Needed(CatalogList.Starred)).steps)
        val replaced = underWay.then(StarsRead(setOf("oas-1"))).after(Needed(CatalogList.Starred))
        assertEquals(fetch(CatalogList.Starred, 2, of = listOf("oas-1")), replaced.steps)
        assertEquals("the older request's answer is not taken", Load.Loading, replaced.state.then(arrived(CatalogList.Starred)).catalog.starred.load)
    }

    @Test
    fun `each request is numbered above every earlier one, whatever its list`() {
        val steps = CatalogList.entries.runningFold(onScreen.after(Needed(CatalogList.Week))) { turn, list -> turn.state.after(Refresh(list)) }.flatMap(CoreTurn::steps)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), steps.map { step -> (step as CoreStep.FetchList).request })
    }

    @Test
    fun `the copy kept on this device stands in until an answer, stays when that fails, and never replaces one`() {
        val savedAt = start.now.minus(600.seconds)
        val kept = SnapshotRead(Snapshot(KeptToday(listOf(onAir), savedAt)))
        val restored = start.then(kept).catalog
        assertTrue(restored.restored)
        assertEquals(Listing(Load.Loaded(listOf(onAir), LastRefresh.Ok), asOf = savedAt), restored.today)
        val stays = onScreen.then(kept, Needed(CatalogList.Today), fetched(CatalogList.Today, 1, failed)).catalog.today
        assertEquals(Load.Loaded(listOf(onAir), LastRefresh.Failed), stays.load)
        assertEquals("read in after the request failed", stays.load, onScreen.then(Needed(CatalogList.Today), fetched(CatalogList.Today, 1, failed), kept).catalog.today.load)
        val answered = onScreen.then(Needed(CatalogList.Today), TodayFetched(1, LoadEvent.Arrived(listOf(untimed))))
        assertEquals(answered.catalog.today, answered.then(kept).catalog.today)
        assertEquals(Catalog(restored = true), start.then(SnapshotRead(null)).catalog)
    }

    @Test
    fun `a copy kept on this device is never fresh, however recently it was saved`() {
        assertEquals(fetch(CatalogList.Today, 1), onScreen.then(SnapshotRead(Snapshot(KeptToday(listOf(onAir), onScreen.now)))).after(Needed(CatalogList.Today)).steps)
    }

    @Test
    fun `today as listed for a surface that does not ask is the last answer or copy, for twelve hours, without what has ended`() {
        assertNull("nothing yet", start.catalog.todayListed(start.now))
        val answered = onScreen.then(Needed(CatalogList.Today), TodayFetched(1, LoadEvent.Arrived(listOf(ended, onAir, untimed)))).catalog
        val at = checkNotNull(answered.today.asOf)
        assertEquals(listOf(onAir, untimed), answered.todayListed(at))
        assertEquals(listOf(untimed), answered.todayListed(at.plus(TODAY_KEPT_FOR)))
        assertNull(answered.todayListed(at.plus(TODAY_KEPT_FOR).plus(1.milliseconds)))
        val savedAt = start.now.minus(TODAY_KEPT_FOR)
        assertEquals(listOf(onAir), start.after(SnapshotRead(Snapshot(KeptToday(listOf(onAir), savedAt))), later = Duration.ZERO).state.catalog.todayListed(start.now))
        assertNull(onScreen.then(Needed(CatalogList.Today), fetched(CatalogList.Today, 1, failed)).catalog.todayListed(start.now))
    }

    private fun item(id: String, expires: Instant?) = ContentItem(contentUid = id, type = "av", publishDate = start.now.minus(7200.seconds), expireDate = expires)

    /** [event] applied [later] than this state's time. */
    private fun CoreState.after(event: CoreEvent, later: Duration = 1.seconds): CoreTurn = reduce(this, event, now.plus(later))

    private fun CoreState.then(vararg events: CoreEvent): CoreState = events.fold(this) { state, event -> state.after(event).state }

    private fun fetch(list: CatalogList, request: Long, revalidate: Boolean = false, of: List<String> = teams) = listOf(CoreStep.FetchList(list, request, revalidate, teams = if (list == CatalogList.Starred) of else emptyList()))

    private fun week(of: List<String> = teams) = StarredWeek(of, from = start.now, until = start.now.plus(7.days), items = listOf(onAir))

    private fun fetched(list: CatalogList, request: Long, result: LoadEvent<Nothing>): CatalogEvent = when (list) {
        CatalogList.Today -> TodayFetched(request, result)
        CatalogList.Week -> WeekFetched(request, result)
        CatalogList.Schools -> SchoolsFetched(request, result)
        CatalogList.Starred -> StarredFetched(request, result)
    }

    private fun arrived(list: CatalogList): CatalogEvent = when (list) {
        CatalogList.Today -> TodayFetched(1, LoadEvent.Arrived(listOf(onAir)))
        CatalogList.Week -> WeekFetched(1, LoadEvent.Arrived(Scheduled(listOf(onAir), listedUntil = null)))
        CatalogList.Schools -> SchoolsFetched(1, LoadEvent.Arrived(listOf(Source(sourceUid = "oas-1320", name = "Dartmouth"))))
        CatalogList.Starred -> StarredFetched(1, LoadEvent.Arrived(week()))
    }
}
