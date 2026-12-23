package app.sideline.radio.ui.components

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.sideline.radio.ui.AtOnce
import app.sideline.radio.ui.NoNodes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Which addresses count as on screen, and when. */
@OptIn(ExperimentalCoroutinesApi::class)
class RowAddressesTest {

    private val rows = RowAddresses()
    private val seen = mutableListOf<Set<String>>()
    private val uncovered = MutableStateFlow(true)

    // LifecycleRegistry asks this whether it runs on the main thread, which the android.jar stub cannot answer.
    @Before
    fun onMain() = ArchTaskExecutor.getInstance().setDelegate(OnMain)

    @After
    fun offMain() = ArchTaskExecutor.getInstance().setDelegate(null)

    @Test
    fun `an address counts once the rows have settled, until its last row goes`() = runTest {
        backgroundScope.launch { rows.tappable(uncovered).toList(seen) }
        listOf("one", "two", "one").forEach(rows::add)
        pass(1.seconds)
        rows.remove("one")
        pass(1.seconds)
        rows.remove("one")
        pass(1.seconds)
        assertEquals(listOf(setOf("one", "two"), setOf("two")), seen)
    }

    @Test
    fun `a row flung past does not count`() = runTest {
        backgroundScope.launch { rows.tappable(uncovered).toList(seen) }
        rows.add("stays")
        pass(1.seconds)
        rows.add("past")
        pass(100.milliseconds)
        rows.remove("past")
        pass(1.seconds)
        assertEquals(listOf(setOf("stays")), seen.distinct())
    }

    @Test
    fun `no row counts under the player, a sheet or drive mode`() = runTest {
        backgroundScope.launch { rows.tappable(uncovered).toList(seen) }
        rows.add("one")
        pass(1.seconds)
        uncovered.value = false
        pass(1.seconds)
        uncovered.value = true
        pass(1.seconds)
        assertEquals(listOf(setOf("one"), emptySet(), setOf("one")), seen)
    }

    @Test
    fun `a row counts while its tab is shown, which stays composed when hidden`() = runTest {
        backgroundScope.launch { rows.tappable(uncovered).toList(seen) }
        val tab = Tab()
        val composed = mutableStateOf(true)
        val recomposer = Recomposer(coroutineContext)
        launch(AtOnce) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(NoNodes, recomposer)
        composition.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides tab, LocalRowAddresses provides rows) { if (composed.value) RowAddress("one") }
        }
        pass(1.seconds)
        tab.lifecycle.currentState = Lifecycle.State.CREATED
        pass(1.seconds)
        tab.lifecycle.currentState = Lifecycle.State.RESUMED
        pass(1.seconds)
        composed.value = false
        pass(1.seconds)
        composition.dispose()
        recomposer.cancel()
        assertEquals(listOf(setOf("one"), emptySet(), setOf("one"), emptySet()), seen)
    }

    private fun TestScope.pass(time: Duration) {
        Snapshot.sendApplyNotifications()
        advanceTimeBy(time)
        runCurrent()
    }

    private class Tab : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    private object OnMain : TaskExecutor() {
        override fun executeOnDiskIO(runnable: Runnable) = runnable.run()

        override fun postToMainThread(runnable: Runnable) = runnable.run()

        override fun isMainThread() = true
    }
}
