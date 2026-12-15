package app.sideline.radio.widget

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

class GameTimeAsksTest {

    @Test
    fun `the app on screen asks as it comes on screen with scores on, at each save of the schedule while they are on, and as they are switched on`() = runTest {
        // A first open: nothing saved yet.
        val on = MutableStateFlow(true)
        val savedAt = MutableStateFlow<Instant?>(null)
        var asks = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { gameTimeAsks(on, savedAt).collect { asks++ } }
        assertEquals(1, asks)

        // The list loads and is saved.
        savedAt.value = Instant.parse("2026-12-13T21:15:00Z")
        assertEquals(2, asks)

        // Off, nothing is asked; switched on again, it is.
        on.value = false
        savedAt.value = Instant.parse("2026-12-13T21:20:00Z")
        assertEquals(2, asks)
        on.value = true
        assertEquals(3, asks)
    }
}
