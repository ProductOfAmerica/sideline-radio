package app.sideline.radio.ui.listen

import androidx.lifecycle.viewModelScope
import app.sideline.radio.data.Favorites
import app.sideline.radio.data.api.HeldCalls
import app.sideline.radio.data.emptiedWhenUnreadable
import app.sideline.radio.data.newInstallSettings
import app.sideline.radio.data.testPreferencesStore
import app.sideline.radio.lists.Older
import app.sideline.radio.rules.Load
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

// Oklahoma's, the oldest of content-replays-page1.json: Load older asks for the page before it.
private const val OLDEST_OF_PAGE1 = "2026-12-05T23:03:21.427Z"

/**
 * Listen's replays while a fetch is under way (ARCHITECTURE.md 5.11, Listen): a pull to refresh cancels an older page
 * under way, and Load older neither cancels a pull to refresh nor asks anything while one runs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ListenFetchesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val held = HeldCalls()

    // The measured first two pages of every school's replays (2026-12-05), and a first page of three hours later.
    private val page1 = fixture("content-replays-page1.json")
    private val page2 = fixture("content-replays-page2.json")
    private val later = fixture("content-replays-12z.json")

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

    /** Listen as it opens, its first page of replays answered with [page1] and shown. */
    private suspend fun TestScope.listenWithFirstPage(): ListenViewModel {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val favorites = Favorites(
            testPreferencesStore(File(folder.root, "favorites.preferences_pb"), scope = backgroundScope, corruptionHandler = emptiedWhenUnreadable()),
            File(folder.root, "same_school.preferences_pb"),
            MutableStateFlow(null),
            ioDispatcher = dispatcher,
        )
        val listen = ListenViewModel(held.api(dispatcher), favorites, newInstallSettings(), defaultDispatcher = dispatcher)
        runCurrent()
        held.answer(held.calls.single(), page1)
        // The switches are read on a thread of their store's own, so the rows go up once both have arrived.
        val shown = listen.state.first { it.shownReplays() != null }.shownReplays()
        assertEquals(Older.Available, shown?.older)
        return listen
    }

    private fun ListenState.shownReplays(): ReplayRows? = ((replays as? Load.Loaded)?.value?.shown as? Load.Loaded)?.value

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()
}
