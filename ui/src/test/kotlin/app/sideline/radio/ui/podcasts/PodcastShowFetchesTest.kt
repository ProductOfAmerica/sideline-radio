package app.sideline.radio.ui.podcasts

import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.Clock
import app.sideline.radio.core.stateAt
import app.sideline.radio.data.api.HeldCalls
import app.sideline.radio.lists.Older
import app.sideline.radio.lists.Paged
import app.sideline.radio.rules.Load
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private const val TEXAS = "utexas:podcast-e5fbcb5e2607469da052aad5ec48a801"

private val EPISODE_IDS = listOf("utexas:podcast-episode-d60831bebeaa56785314f07291bb65af", "utexas:podcast-episode-4337723d7355186578b6571537f7eb6a")

// The older of the two in podcast-episodes.json: Load older asks for the page before it.
private const val OLDEST_EPISODE = "2026-12-04T02:00:00Z"

/**
 * A show page's episodes while a fetch is under way ([LatestWins] keys each fetch): a pull to refresh cancels an older
 * page under way, and Load older neither cancels a pull to refresh nor asks anything while one runs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PodcastShowFetchesTest {

    private val held = HeldCalls()

    // Texas's show and its two newest episodes (2026-12-04), and two older episodes of Michigan's, which stand in for
    // Texas's older page: the page shows whatever the server sends. The show without its description, whose HTML only
    // the phone can read (android.text.Html; the stub in android.jar throws).
    private val show = Json.encodeToString(JsonObject(Json.parseToJsonElement(fixture("podcast-show.json")).jsonObject - "description"))
    private val episodes = fixture("podcast-episodes.json")
    private val older = fixture("episodes-older.json")

    // After the newest episode was published, which the page lists only once it is.
    private var now = Instant.parse("2026-12-05T12:00:00Z")
    private val clock = Clock { now }

    @Before
    fun onMain() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun offMain() = Dispatchers.resetMain()

    @Test
    fun `a pull to refresh cancels an older page under way, whose answer never lands`() = runTest {
        val page = pageWithFirstEpisodes()
        page.loadOlder()
        runCurrent()
        val olderPage = held.made(since = 2) { url -> url.queryParameter("dateBefore") == OLDEST_EPISODE }

        val pull = launch { page.refresh() }
        runCurrent()

        assertTrue("the older page is cancelled", olderPage.isCanceled())
        answerShowAndEpisodes(since = 3)
        pull.join()
        val refreshed = page.episodes()
        assertEquals(EPISODE_IDS, refreshed?.items?.map { it.contentUid })
        assertEquals(Older.Available, refreshed?.older)
        // OkHttp drops the cancelled call's answer: the episodes stay as the refresh left them.
        held.answer(olderPage, older)
        runCurrent()
        assertEquals(refreshed, page.episodes())
        page.viewModelScope.cancel()
    }

    @Test
    fun `Load older during a pull to refresh asks nothing and leaves the refresh to land`() = runTest {
        val page = pageWithFirstEpisodes()
        val pull = launch { page.refresh() }
        runCurrent()
        val refresh = held.calls.drop(2)
        assertEquals(true, page.episodes()?.refreshing)

        page.loadOlder()
        runCurrent()

        assertEquals("no older page is asked for", 4, held.calls.size)
        assertFalse("the refresh is not cancelled", refresh.any(Call::isCanceled))
        answerShowAndEpisodes(since = 2)
        pull.join()
        val refreshed = page.episodes()
        assertEquals(EPISODE_IDS, refreshed?.items?.map { it.contentUid })
        assertEquals(false, refreshed?.refreshing)
        page.viewModelScope.cancel()
    }

    @Test
    fun `coming on screen asks again only once the answer is over a minute old, and never over older episodes`() = runTest {
        val page = pageWithFirstEpisodes()
        now += 1.minutes
        page.refreshIfStale()
        runCurrent()
        assertEquals("fresh", 2, held.calls.size)

        now += 1.seconds
        page.refreshIfStale()
        runCurrent()
        assertEquals(4, held.calls.size)
        answerShowAndEpisodes(since = 2)
        runCurrent()

        page.loadOlder()
        runCurrent()
        held.answer(held.made(since = 4) { url -> url.queryParameter("dateBefore") == OLDEST_EPISODE }, older)
        runCurrent()
        now += 1.hours
        page.refreshIfStale()
        runCurrent()
        assertEquals("left for a pull", 5, held.calls.size)
        page.viewModelScope.cancel()
    }

    /** The page as it opens, its show and newest episodes answered and shown. */
    private fun TestScope.pageWithFirstEpisodes(): PodcastShowViewModel {
        val page = PodcastShowViewModel(held.api(StandardTestDispatcher(testScheduler)), TEXAS, clock, MutableStateFlow(stateAt(now)))
        runCurrent()
        answerShowAndEpisodes(since = 0)
        runCurrent()
        assertEquals(Older.Available, page.episodes()?.older)
        return page
    }

    /** Answers the show's record and its newest episodes, asked together since the first [since] calls. */
    private fun TestScope.answerShowAndEpisodes(since: Int) {
        held.answer(held.made(since) { url -> url.encodedPath == "/content/$TEXAS" }, show)
        runCurrent()
        held.answer(held.made(since) { url -> url.queryParameter("parentContentUid") == TEXAS }, episodes)
    }

    private fun PodcastShowViewModel.episodes(): Paged? = (state.value as? Load.Loaded)?.value?.episodes

    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()
}
