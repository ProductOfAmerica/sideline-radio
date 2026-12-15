package app.sideline.radio.ui.listen

import app.sideline.radio.data.Chip
import app.sideline.radio.data.Conference
import app.sideline.radio.data.Sport
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.encodeContexts
import app.sideline.radio.data.api.nextPageBefore
import app.sideline.radio.lists.Older
import app.sideline.radio.lists.OlderEvent
import app.sideline.radio.lists.Paged
import app.sideline.radio.lists.afterFirstPage
import app.sideline.radio.lists.firstPage
import app.sideline.radio.lists.next
import app.sideline.radio.lists.withFirstPage
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** How Load older grows a list, what ends it, how a pull to refresh merges its first page, and what a replay list asks the server for. */
class PagesTest {

    // The two measured pages of every school's replays (2026-12-05, the second asked with dateBefore at the first's
    // oldest publishDate), trimmed: the second repeats the first's last three, one at its boundary and two after it.
    private val page1 = items("content-replays-page1.json")
    private val page2 = items("content-replays-page2.json")

    // A pull to refresh: the first page asked for again, merged over the pages held. The three pages Load
    // older moves through above, newest first: 12z (Houston's to UNLV's), 0203z (Montana's to Murray
    // State's) and 2231z (Toledo's to Louisiana Tech's).

    private val p12z = items("content-replays-12z.json")
    private val p0203z = items("content-replays-0203z.json")
    private val p2231z = items("content-replays-2231z.json")

    @Test
    fun `a first page offers older ones, and an empty one does not`() {
        assertEquals(Paged(page1, Older.Available), firstPage(page1))
        assertEquals(Paged(emptyList(), Older.Ended), firstPage(emptyList()))
    }

    @Test
    fun `an older page is added after the list without what it repeats`() {
        val shown = firstPage(page1).then(OlderEvent.Asked, OlderEvent.Arrived(page2))

        assertEquals(
            listOf(
                "miamiohio:allaccess-Archive-6891",
                "wakeforest:allaccess-Archive-5394",
                "wku:allaccess-Archive-4103",
                "oklahoma:allaccess-Archive-16321",
                "emu:allaccess-Archive-1273",
                "umichigan:allaccess-Archive-35348",
            ),
            shown.items.map { it.contentUid },
        )
        assertEquals(Older.Available, shown.older)
        // The next page is asked for before the oldest now shown: Michigan's, archived at 23:02:42.
        assertEquals(Instant.parse("2026-12-05T23:02:42Z"), shown.items.nextPageBefore())
    }

    @Test
    fun `Load older moves on page after page, each asked before the oldest row shown, until a page adds nothing`() {
        // The device test of 2026-12-06: the first page (dateBefore 12:00Z) and the one Load older got for
        // 02:03:15.207Z, from the phone's HTTP cache, trimmed to their ends. The third is what question 4
        // measured below 22:31:31Z, starting with the last minute before that bound as pages one and two did.
        val second = items("content-replays-0203z.json")
        val third = items("content-replays-2231z.json")
        var shown = firstPage(items("content-replays-12z.json"))
        assertEquals(Instant.parse("2026-12-06T02:03:15.207Z"), shown.items.nextPageBefore())

        // It repeats the first page's last two: Montana's, after the bound, and UNLV's, at it.
        shown = shown.then(OlderEvent.Asked, OlderEvent.Arrived(second))
        assertEquals(Older.Available, shown.older)
        assertEquals(8, shown.items.size)
        assertEquals(Instant.parse("2026-12-05T22:31:31.233Z"), shown.items.nextPageBefore())

        // It repeats the second page's last four.
        shown = shown.then(OlderEvent.Asked, OlderEvent.Arrived(third))
        assertEquals(Older.Available, shown.older)
        assertEquals(
            listOf("stephenfaustin:allaccess-Archive-645", "rice:allaccess-Archive-11977", "latech:allaccess-Archive-15865"),
            shown.items.drop(8).map { it.contentUid },
        )
        assertEquals(Instant.parse("2026-12-05T05:33:57.823Z"), shown.items.nextPageBefore())
        assertEquals(shown.items.size, shown.items.distinctBy { it.contentUid }.size)

        // A page that only repeats the oldest row, as the inclusive bound does at the end, ends the list.
        val ended = shown.then(OlderEvent.Asked, OlderEvent.Arrived(third.takeLast(1)))
        assertEquals(Paged(shown.items, Older.Ended), ended)
    }

    @Test
    fun `a show's older episodes are added after its newest`() {
        // Michigan's newest episode (question 6) and its two before 5 October (question 7).
        val newest = items("episodes-latest.json").take(1)

        val shown = firstPage(newest).then(OlderEvent.Asked, OlderEvent.Arrived(items("episodes-older.json")))

        assertEquals(listOf("2026-12-06T00:02:00Z", "2026-10-03T22:57:00Z", "2026-10-01T23:00:00Z"), shown.items.map { it.publishDate.toString() })
        assertEquals(Older.Available, shown.older)
    }

    @Test
    fun `a page that adds nothing ends the list`() {
        // The API's boundary is inclusive, so the last page repeats the oldest shown and holds nothing more.
        val repeated = firstPage(page1).then(OlderEvent.Asked, OlderEvent.Arrived(page1.takeLast(1)))
        val empty = firstPage(page1).then(OlderEvent.Asked, OlderEvent.Arrived(emptyList()))

        assertEquals(Paged(page1, Older.Ended), repeated)
        assertEquals(Paged(page1, Older.Ended), empty)
    }

    @Test
    fun `a failed ask can be made again, and asking from the first page again drops one under way`() {
        val failed = firstPage(page1).then(OlderEvent.Asked, OlderEvent.LoadFailed("offline"))

        assertEquals(Paged(page1, Older.Failed("offline")), failed)
        assertEquals(Older.Loading, failed.then(OlderEvent.Asked).older)
        assertEquals(Older.Available, firstPage(page1).then(OlderEvent.Asked, OlderEvent.RefreshStarted).older)
    }

    @Test
    fun `a second tap changes nothing, and no page arrives unasked`() {
        val loading = firstPage(page1).then(OlderEvent.Asked)
        val ended = firstPage(emptyList())

        assertEquals(loading, loading.then(OlderEvent.Asked))
        assertEquals(ended, ended.then(OlderEvent.Asked))
        for (paged in listOf(firstPage(page1), ended, loading.then(OlderEvent.LoadFailed("offline")))) {
            assertThrows("${paged.older} takes a page", IllegalStateException::class.java) { paged.next(OlderEvent.Arrived(page2)) }
        }
    }

    @Test
    fun `a refresh puts the new rows first, takes the rows it repeats as it has them, and keeps the older pages`() {
        // As if loaded when Montana's was the newest, and paged once.
        val held = firstPage(p0203z).then(OlderEvent.Asked, OlderEvent.Arrived(p2231z))
        // Houston's is newer; the fresh page repeats Montana's and UNLV's.
        val shown = refreshed(held, p12z)

        assertEquals(
            listOf(
                "houston:allaccess-Archive-4475", "umt:allaccess-Archive-6563", "unlv:allaccess-Archive-1442",
                "providence:allaccess-Archive-2315", "utrockets:allaccess-Archive-10330", "iub:allaccess-Archive-18505",
                "uwmilwaukee:allaccess-Archive-173", "murraystate:allaccess-Archive-34", "stephenfaustin:allaccess-Archive-645",
                "rice:allaccess-Archive-11977", "latech:allaccess-Archive-15865",
            ),
            shown.items.map { it.contentUid },
        )
        // The saved copies of a row decode equal, so only identity tells the fresh page's from the held one's.
        for (index in p12z.indices) assertSame(p12z[index], shown.items[index])
        for (index in 3 until shown.items.size) assertSame(held.items[index - 1], shown.items[index])
        assertEquals(Older.Available, shown.older)
        // Load older still asks before the oldest row held: Louisiana Tech's.
        assertEquals(Instant.parse("2026-12-05T05:33:57.823Z"), shown.items.nextPageBefore())
    }

    @Test
    fun `a refresh with nothing new changes no row, and a whole list stays whole`() {
        val held = firstPage(p12z).then(OlderEvent.Asked, OlderEvent.Arrived(p0203z))
        val whole = held.then(OlderEvent.Asked, OlderEvent.Arrived(p0203z.takeLast(1)))
        assertEquals(Older.Ended, whole.older)

        assertEquals(held, refreshed(held, p12z))
        assertEquals(whole, refreshed(whole, p12z))
    }

    @Test
    fun `a refresh that does not reach the rows held starts the list again from it, so Load older can bring what lies between`() {
        // Loaded on the evening of 5 December (Miami's to Michigan's, 23:29 to 23:02) and refreshed the next
        // day: the fresh page ends at UNLV's, at 02:03, newer than every row held.
        val held = firstPage(page1).then(OlderEvent.Asked, OlderEvent.Arrived(page2))
        val ended = held.then(OlderEvent.Asked, OlderEvent.Arrived(page2.takeLast(1)))

        val shown = refreshed(held, p12z)
        assertEquals(Paged(p12z, Older.Available), shown)
        assertEquals(Paged(p12z, Older.Available), refreshed(ended, p12z))

        // Providence's, at 02:02, was in neither: Load older asks before UNLV's and brings it under it.
        val older = shown.then(OlderEvent.Asked, OlderEvent.Arrived(p0203z))
        assertEquals("providence:allaccess-Archive-2315", older.items[3].contentUid)
    }

    @Test
    fun `a held row the fresh page no longer lists goes, and an empty fresh page empties the list`() {
        val held = firstPage(p12z).then(OlderEvent.Asked, OlderEvent.Arrived(p0203z))
        // As if Montana's archive had been taken down.
        val withoutMontana = p12z.filter { it.contentUid != "umt:allaccess-Archive-6563" }

        val shown = refreshed(held, withoutMontana)

        assertEquals(held.items.filter { it.contentUid != "umt:allaccess-Archive-6563" }, shown.items)
        assertEquals(Paged(emptyList(), Older.Ended), refreshed(held, emptyList()))
    }

    @Test
    fun `a refresh clears a failed ask, and never lands on a page under way`() {
        val failed = firstPage(p12z).then(OlderEvent.Asked, OlderEvent.LoadFailed("offline"))

        assertEquals(Paged(p12z, Older.Available), refreshed(failed, p12z))
        assertThrows(IllegalStateException::class.java) { firstPage(p12z).then(OlderEvent.Asked, OlderEvent.Refreshed(p12z)) }
    }

    @Test
    fun `the first load and a retry after a failed one take the page as it is, and a list held merges it`() {
        val held = firstPage(p0203z).then(OlderEvent.Asked, OlderEvent.Arrived(p2231z))

        assertEquals(firstPage(p12z), Load.Loading.withFirstPage(p12z))
        assertEquals(firstPage(p12z), Load.Failed("offline").withFirstPage(p12z))
        assertEquals(held.next(OlderEvent.Refreshed(p12z)), Load.Loaded(held, LastRefresh.Ok).withFirstPage(p12z))
    }

    @Test
    fun `a refresh keeps a show's older episodes`() {
        // Michigan's newest episode (question 6) and its two before 5 October (question 7).
        val newest = items("episodes-latest.json").take(1)
        val held = firstPage(newest).then(OlderEvent.Asked, OlderEvent.Arrived(items("episodes-older.json")))

        val shown = refreshed(held, newest)

        assertEquals(listOf("2026-12-06T00:02:00Z", "2026-10-03T22:57:00Z", "2026-10-01T23:00:00Z"), shown.items.map { it.publishDate.toString() })
        assertEquals(Older.Available, shown.older)
    }

    @Test
    fun `a replay list asks the server for its chip's sport or conference, and All for neither`() {
        assertEquals("", encodeContexts(replayFilters(null)))
        assertEquals("sport=mbball", encodeContexts(replayFilters(Chip.SportChip(Sport(key = "mbball", label = "Men's basketball")))))
        assertEquals("conference=sec", encodeContexts(replayFilters(Chip.ConferenceChip(Conference(key = "sec", name = "SEC")))))
    }

    @Test
    fun `starting a first-page refresh drops an older page under way and blocks Load older until the refresh finishes or fails`() {
        val loadingOlder = firstPage(p0203z).then(OlderEvent.Asked)
        val refreshing = loadingOlder.next(OlderEvent.RefreshStarted)
        assertEquals(Paged(p0203z, Older.Available, refreshing = true), refreshing)
        assertEquals(false, refreshing.canLoadOlder)
        // Tapping Load older while refreshing does not start an older-page load.
        assertEquals(refreshing, refreshing.next(OlderEvent.Asked))

        // If the refresh fails, the rows held stay and Load older unlocks immediately.
        val failedRefresh = Load.Loaded(refreshing, LastRefresh.Ok).afterFirstPage(app.sideline.radio.rules.LoadEvent.LoadFailed("offline"))
        val kept = (failedRefresh as Load.Loaded).value
        assertEquals(LastRefresh.Failed, failedRefresh.lastRefresh)
        assertEquals(Paged(p0203z, Older.Available), kept)
        assertEquals(true, kept.canLoadOlder)

        // If the refresh succeeds, the fresh first page merges and unlocks Load older.
        val succeededRefresh = Load.Loaded(refreshing, LastRefresh.Ok).afterFirstPage(app.sideline.radio.rules.LoadEvent.Arrived(p12z))
        val merged = (succeededRefresh as Load.Loaded).value
        assertEquals(false, merged.refreshing)
        assertEquals(true, merged.canLoadOlder)
    }

    private fun Paged.then(vararg events: OlderEvent) = events.fold(this) { paged, event -> paged.next(event) }

    private fun refreshed(held: Paged, page: List<ContentItem>) = held.then(OlderEvent.RefreshStarted, OlderEvent.Refreshed(page))

    private fun items(name: String): List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/$name")).readText())
}
