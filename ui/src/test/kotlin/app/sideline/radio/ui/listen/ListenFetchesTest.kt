package app.sideline.radio.ui.listen

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.Clock
import app.sideline.radio.core.stateAt
import app.sideline.radio.data.api.HeldCalls
import app.sideline.radio.lists.Older
import app.sideline.radio.rules.Load
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.time.Instant

// Oklahoma's, the oldest of content-replays-page1.json: Load older asks for the page before it.
private const val OLDEST_OF_PAGE1 = "2026-12-05T23:03:21.427Z"

/**
 * Listen's replays while a fetch is under way ([LatestWins] keys each fetch): a pull to refresh cancels an older page
 * under way, and Load older neither cancels a pull to refresh nor asks anything while one runs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ListenFetchesTest {

    private val held = HeldCalls()

    // The measured first two pages of every school's replays (2026-12-05), and a first page of three hours later.
    private val page1 = fixture("content-replays-page1.json")
    private val page2 = fixture("content-replays-page2.json")
    private val later = fixture("content-replays-12z.json")

    // After every replay those pages hold.
    private val clock = Clock { Instant.parse("2026-12-06T12:00:00Z") }
    private val core = MutableStateFlow(stateAt(clock.now()))

    @Before
    fun onMain() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun offMain() = Dispatchers.resetMain()

    @Test
    fun `a pull to refresh cancels an older page under way, whose answer never lands`() = runTest {
        val listen = listenWithFirstPage()
        listen.loadOlder()
        runCurrent()
        val older = held.made(since = 1) { url -> url.queryParameter("dateBefore") == OLDEST_OF_PAGE1 }

        val pull = launch { listen.refresh() }
        runCurrent()

        assertTrue("the older page is cancelled", older.isCanceled())
        held.answer(held.made(since = 2) { true }, later)
        pull.join()
        val refreshed = listen.state.value.shownReplays()
        assertEquals(listOf("houston", "umt", "unlv"), refreshed?.rows?.map { it.id.substringBefore(':') })
        assertEquals(Older.Available, refreshed?.older)
        // OkHttp drops the cancelled call's answer: the rows stay as the refresh left them.
        held.answer(older, page2)
        runCurrent()
        assertEquals(refreshed, listen.state.value.shownReplays())
        listen.viewModelScope.cancel()
    }

    @Test
    fun `Load older during a pull to refresh asks nothing and leaves the refresh to land`() = runTest {
        val listen = listenWithFirstPage()
        val pull = launch { listen.refresh() }
        runCurrent()
        val refresh = held.calls.last()
        assertEquals(true, listen.state.value.shownReplays()?.refreshing)

        listen.loadOlder()
        runCurrent()

        assertEquals("no older page is asked for", 2, held.calls.size)
        assertFalse("the refresh is not cancelled", refresh.isCanceled())
        held.answer(refresh, later)
        pull.join()
        val refreshed = listen.state.value.shownReplays()
        assertEquals(listOf("houston", "umt", "unlv"), refreshed?.rows?.map { it.id.substringBefore(':') })
        assertEquals(false, refreshed?.refreshing)
        listen.viewModelScope.cancel()
    }

    @Test
    fun `the list and the chip chosen before the process ended are shown again and asked for`() = runTest {
        val saved = SavedStateHandle(mapOf("list" to "Podcasts", "chip" to "sport:football"))
        val dispatcher = StandardTestDispatcher(testScheduler)
        val listen = ListenViewModel(held.api(dispatcher), starred = flowOf(emptySet()), liveScores = flowOf(true), clock = clock, saved = saved, core = core, defaultDispatcher = dispatcher)
        val shown = listen.state.first { it.list == ListenList.Podcasts }
        runCurrent()

        assertEquals(Load.Loading, shown.podcasts)
        // All's replays, which the chips come from, the chip's, and the podcasts'.
        assertTrue(held.calls.any { call -> "football" in call.request().url.toString() })
        assertTrue(held.calls.size >= 3)
        listen.viewModelScope.cancel()
    }

    /** Listen as it opens, its first page of replays answered with [page1] and shown. */
    private suspend fun TestScope.listenWithFirstPage(): ListenViewModel {
        val dispatcher = StandardTestDispatcher(testScheduler)
        // As a new install has them: no team starred, live scores on.
        val listen = ListenViewModel(held.api(dispatcher), starred = flowOf(emptySet()), liveScores = flowOf(true), clock = clock, saved = SavedStateHandle(), core = core, defaultDispatcher = dispatcher)
        runCurrent()
        held.answer(held.calls.single(), page1)
        val shown = listen.state.first { it.shownReplays() != null }.shownReplays()
        assertEquals(Older.Available, shown?.older)
        return listen
    }

    private fun ListenState.shownReplays(): ReplayRows? = ((replays as? Load.Loaded)?.value?.shown as? Load.Loaded)?.value

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()
}
