package app.sideline.radio.ui.components

import app.sideline.radio.core.Catalog
import app.sideline.radio.core.stateAt
import app.sideline.radio.time.EPOCH
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** A screen's own list that could not load is tried once more each time the network comes back. */
@OptIn(ExperimentalCoroutinesApi::class)
class NetworkRetriesTest {

    private val core = MutableStateFlow(stateAt(EPOCH))
    private val retries = NetworkRetries<String>(core)
    private val missed = MutableStateFlow(false)

    @Test
    fun `a failed list is tried once after the network comes back, one failing later too`() = runTest {
        retries.asked("list")
        var tries = 0
        val shown = launch {
            retries.whileShown(missed) { failed ->
                if (retries.owes("list", failed)) {
                    retries.asked("list")
                    tries++
                }
            }
        }
        // Under way as the network comes back, it fails after.
        runCurrent()
        networkReturns()
        assertEquals(0, tries)
        missed.value = true
        runCurrent()
        assertEquals(1, tries)

        // The try fails too: no more until the network comes back again.
        missed.value = false
        runCurrent()
        missed.value = true
        runCurrent()
        assertEquals(1, tries)
        networkReturns()
        assertEquals(2, tries)
        shown.cancel()
    }

    @Test
    fun `a list off screen as the network comes back is tried as it is next shown, and one never asked for is not`() = runTest {
        retries.asked("list")
        missed.value = true
        networkReturns()

        var tries = 0
        val shown = launch { retries.whileShown(missed) { failed -> tries += listOf("list", "other").count { list -> retries.owes(list, failed) } } }
        runCurrent()

        assertEquals(1, tries)
        shown.cancel()
    }

    private fun TestScope.networkReturns() {
        core.value = core.value.copy(catalog = Catalog(returns = core.value.catalog.returns + 1))
        runCurrent()
    }
}
