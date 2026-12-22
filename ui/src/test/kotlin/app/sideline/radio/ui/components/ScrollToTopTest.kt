package app.sideline.radio.ui.components

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.ScrollableState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScrollToTopTest {

    @Test
    fun `a finger that stops one scroll leaves the next ask answered`() = runTest {
        val list = ScrollableState { delta -> delta }
        val asked = MutableSharedFlow<Unit>()
        var scrolls = 0
        backgroundScope.launch {
            asked.collectEachScroll {
                list.scroll {
                    scrolls++
                    awaitCancellation()
                }
            }
        }
        runCurrent()
        asked.emit(Unit)
        runCurrent()

        // As a drag takes the list from a scroll under way.
        list.scroll(MutatePriority.UserInput) {}
        runCurrent()
        asked.emit(Unit)
        runCurrent()

        assertEquals(2, scrolls)
        assertEquals(1, asked.subscriptionCount.value)
    }
}
