package app.sideline.radio.ui

import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** When a tab's lifecycle follows the tab being shown or hidden. */
@OptIn(ExperimentalCoroutinesApi::class)
class TabLifecycleTest {

    // LifecycleRegistry asks this whether it runs on the main thread, which the android.jar stub cannot answer.
    @Before
    fun onMain() = ArchTaskExecutor.getInstance().setDelegate(OnMain)

    @After
    fun offMain() = ArchTaskExecutor.getInstance().setDelegate(null)

    @Test
    fun `a tab shown is resumed, and one hidden paused, as the frame that shows or hides it is applied`() {
        // Whether the tab was shown, and its lifecycle's state, in each frame applied.
        val seen = mutableListOf<Pair<Boolean, Lifecycle.State>>()
        runTest {
            val shown = mutableStateOf(false)
            val recomposer = Recomposer(coroutineContext)
            launch(AtOnce) { recomposer.runRecomposeAndApplyChanges() }
            val composition = Composition(NoNodes, recomposer)
            composition.setContent {
                CompositionLocalProvider(LocalLifecycleOwner provides Resumed) {
                    val showing = shown.value
                    val tab = rememberTabLifecycleOwner(if (showing) Lifecycle.State.RESUMED else Lifecycle.State.CREATED)
                    // Run as the frame applies, after the tab's own effects: what the frame's draw, which follows, sees.
                    SideEffect { seen += showing to tab.lifecycle.currentState }
                }
            }
            advanceUntilIdle()
            listOf(true, false).forEach { value ->
                shown.value = value
                Snapshot.sendApplyNotifications()
                advanceUntilIdle()
            }
            composition.dispose()
            recomposer.cancel()
        }
        // Hidden, shown, hidden again, however many frames each took.
        assertEquals(listOf(false, true, false), seen.map { it.first }.fold(emptyList<Boolean>()) { runs, showing -> if (runs.lastOrNull() == showing) runs else runs + showing })
        assertEquals(seen.map { (showing, _) -> showing to if (showing) Lifecycle.State.RESUMED else Lifecycle.State.CREATED }, seen)
    }
}

private object Resumed : LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
}

private object OnMain : TaskExecutor() {
    override fun executeOnDiskIO(runnable: Runnable) = runnable.run()

    override fun postToMainThread(runnable: Runnable) = runnable.run()

    override fun isMainThread() = true
}
