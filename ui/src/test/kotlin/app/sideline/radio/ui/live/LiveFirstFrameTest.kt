package app.sideline.radio.ui.live

import app.sideline.radio.FIRST_ROWS
import app.sideline.radio.data.Matchup
import app.sideline.radio.golden.DAY
import app.sideline.radio.lists.LiveDay
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.FirstFrame
import app.sideline.radio.ui.FirstFrameEvent
import app.sideline.radio.ui.FirstFrameGate
import app.sideline.radio.ui.MAX_HOLD
import app.sideline.radio.ui.ROWS_AFTER_LOGOS
import app.sideline.radio.ui.components.HERO_LOGO
import app.sideline.radio.ui.components.ROW_LOGO
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

private val SELECTED = 200.milliseconds
private val LOADING = 300.milliseconds
private val ROWS_DEADLINE = MAX_HOLD - ROWS_AFTER_LOGOS

/** Live's part of the first-frame gate: the images its selector lists for the first frame, and the wait for them. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveFirstFrameTest {

    // The golden rows' day at the moment the device saved it, a team of a game then on air starred so that Live has a hero.
    private val at = Instant.parse("2026-12-12T21:28:00Z")
    private val zone = TimeZone.of("America/Chicago")
    private val onAirGame = todayAt(at, DAY, zone).onAir.first { row -> row.away != null }
    private val today = todayAt(at, DAY, zone, starred = onAirGame.sourceUids.toSet())
    private val rows = today.mine + today.onAir + today.later + today.finished

    private val waiting = LiveState(LiveDay.Today, Load.Loading, Load.Loading, scoresCannotConnect = false)
    private val withRows = waiting.copy(today = Load.Loaded(today, LastRefresh.Ok))

    @Test
    fun `the first frame waits for the hero card's logos at its size and the first rows' at theirs, in Live's order`() {
        val hero = checkNotNull(today.hero) { "The starred game on air is the hero" }
        assertTrue("the list is longer than the rows waited for", rows.size > FIRST_ROWS)

        val (heroImages, rowImages) = today.firstImages()

        assertEquals(ListedImages(listOfNotNull(hero.home.logoUrl, hero.away?.logoUrl), HERO_LOGO), heroImages)
        assertEquals(ROW_LOGO, rowImages.size)
        assertEquals(rows.asSequence().take(FIRST_ROWS).flatMap(::logosOf).distinct().toList(), rowImages.urls)
        // The listener's game heads the rows, as it heads the list.
        assertEquals(logosOf(today.mine.first()), rowImages.urls.take(logosOf(today.mine.first()).size))
    }

    @Test
    fun `no hero card waits for no hero logo`() {
        val noHero = todayAt(at, DAY, zone)

        assertEquals(ListedImages(emptyList(), HERO_LOGO), noHero.firstImages().first())
    }

    @Test
    fun `while the gate waits Live composes no rows of today, and after it what its selector gives`() {
        assertEquals(waiting, withRows.heldBy(FirstFrame.Waiting))
        val upcoming = withRows.copy(day = LiveDay.Upcoming, scoresCannotConnect = true)
        assertEquals(upcoming.copy(today = Load.Loading), upcoming.heldBy(FirstFrame.Waiting))

        assertSame(withRows, withRows.heldBy(FirstFrame.RowsUp))
        assertSame(withRows, withRows.heldBy(FirstFrame.Shown))
    }

    @Test
    fun `the rows go up once the selector has them and their images are in memory`() = runTest {
        val gate = gate()
        val live = MutableStateFlow(waiting)
        val loaded = mutableListOf<List<ListedImages>>()
        val holding = launch {
            gate.holdForRows(keptToday = { true }, live) { images ->
                delay(LOADING)
                loaded += images
            }
        }
        advanceTimeBy(SELECTED)
        live.value = withRows
        advanceTimeBy(LOADING - 1.milliseconds)
        assertEquals(FirstFrame.Waiting, gate.frame.value)

        advanceTimeBy(1.milliseconds)
        runCurrent()

        assertEquals(FirstFrame.RowsUp, gate.frame.value)
        assertEquals((SELECTED + LOADING).inWholeMilliseconds, currentTime)
        assertEquals(listOf(today.firstImages()), loaded)
        assertTrue(holding.isCompleted)
    }

    @Test
    fun `images slower than the wait leave the rows to go up before the cap, and go on loading for the rows to find`() = runTest {
        val gate = gate()
        val done = CompletableDeferred<Unit>()
        launch { gate.holdForRows(keptToday = { true }, MutableStateFlow(withRows)) { done.await() } }

        advanceTimeBy(ROWS_DEADLINE - 1.milliseconds)
        assertEquals(FirstFrame.Waiting, gate.frame.value)
        advanceTimeBy(1.milliseconds)
        runCurrent()

        assertEquals(FirstFrame.RowsUp, gate.frame.value)
        done.complete(Unit)
        advanceUntilIdle()
        assertTrue(done.isCompleted)
    }

    @Test
    fun `rows that do not come in time go up when they come, as the selector gives them`() = runTest {
        val gate = gate()
        var asked = false
        launch { gate.holdForRows(keptToday = { true }, MutableStateFlow(waiting)) { asked = true } }

        advanceTimeBy(ROWS_DEADLINE)
        runCurrent()

        assertEquals(FirstFrame.RowsUp, gate.frame.value)
        assertFalse(asked)
    }

    @Test
    fun `a copy of today's list read in late counts against the same wait`() = runTest {
        val gate = gate()
        val readLate: suspend () -> Boolean = {
            delay(MAX_HOLD)
            true
        }
        launch { gate.holdForRows(readLate, MutableStateFlow(withRows), load = {}) }

        advanceTimeBy(ROWS_DEADLINE)
        runCurrent()

        assertEquals(FirstFrame.RowsUp, gate.frame.value)
    }

    @Test
    fun `with no copy of today's list kept the rows wait for the network, and the launch screen does not`() = runTest {
        val gate = gate()
        var asked = false
        launch { gate.holdForRows(keptToday = { false }, MutableStateFlow(waiting)) { asked = true } }

        runCurrent()

        assertEquals(FirstFrame.Shown, gate.frame.value)
        assertFalse(asked)
    }

    @Test
    fun `a failed list has no images to wait for`() = runTest {
        val gate = gate()
        var asked = false
        launch { gate.holdForRows(keptToday = { true }, MutableStateFlow(waiting.copy(today = Load.Failed("No internet connection")))) { asked = true } }

        runCurrent()

        assertEquals(FirstFrame.RowsUp, gate.frame.value)
        assertFalse(asked)
    }

    @Test
    fun `a gate already past waiting, as after a rotation or another screen first, waits for nothing`() = runTest {
        val gate = gate()
        gate.post(FirstFrameEvent.ScreenShown)
        var asked = false

        gate.holdForRows(keptToday = { true }, MutableStateFlow(withRows)) { asked = true }

        assertEquals(FirstFrame.Shown, gate.frame.value)
        assertFalse(asked)
    }

    /** A gate whose activity was created at the test's time 0, on the test's clock. */
    private fun TestScope.gate() = FirstFrameGate(started = Duration.ZERO, uptime = { currentTime.milliseconds })

    private fun logosOf(row: Matchup): List<String> = listOfNotNull(row.home.logoUrl, row.away?.logoUrl)
}
