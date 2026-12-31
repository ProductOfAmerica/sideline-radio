package app.sideline.radio.ui.settings

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.snapshots.Snapshot
import app.sideline.radio.ui.AtOnce
import app.sideline.radio.ui.NoNodes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When Settings goes to its top for an update. */
@OptIn(ExperimentalCoroutinesApi::class)
class BringUpdateIntoViewTest {
    private val asked = mutableStateOf<String?>(null)
    private var inView = false
    private var toTop = 0

    @Test
    fun `an update asked for with its row out of view brings the page to its top, once`() {
        page {
            assertEquals("while it is only offered", 0, toTop)

            ask("0.7.0")
            assertEquals(1, toTop)

            // The listener's no to Android, and another tap on the row.
            ask(null)
            ask("0.7.0")
            assertEquals(1, toTop)

            ask("0.8.0")
            assertEquals("a later version", 2, toTop)
        }
    }

    @Test
    fun `an update asked for on its own row moves nothing`() {
        inView = true
        page { ask("0.7.0") }

        assertEquals(0, toTop)
    }

    @Test
    fun `a page opened again shows an update asked for meanwhile, and stays in place for one it has shown`() {
        val offered = page()
        asked.value = "0.7.0"
        val shown = page(offered)
        assertEquals(1, toTop)

        // A failure is read only once the newest release is, which takes the page a moment.
        asked.value = null
        page(shown) { ask("0.7.0") }
        assertEquals(1, toTop)
    }

    @Test
    fun `a row partly under the status bar or past the page's end is not in view`() {
        assertTrue(rowAt(0).showsWhole("row"))
        assertTrue(rowAt(300).showsWhole("row"))
        assertFalse("its last line alone is left", rowAt(-1).showsWhole("row"))
        assertFalse("its last line is cut off", rowAt(301).showsWhole("row"))
        assertFalse(rowAt(0).showsWhole("another row"))
    }

    /** A list of 400 px, and 50 of padding above and 30 below, with a row of 100 at [offset]. */
    private fun rowAt(offset: Int): LazyListLayoutInfo = object : LazyListLayoutInfo {
        override val visibleItemsInfo = listOf(
            object : LazyListItemInfo {
                override val index = 0
                override val key = "row"
                override val offset = offset
                override val size = 100
            },
        )
        override val viewportStartOffset = -50
        override val viewportEndOffset = 430
        override val afterContentPadding = 30
        override val totalItemsCount = 1
    }

    private fun TestScope.ask(value: String?) {
        asked.value = value
        Snapshot.sendApplyNotifications()
        advanceUntilIdle()
    }

    /** Composes the page's part, with what an earlier one [saved], for [test], and returns what it saves as it closes. */
    private fun page(saved: Map<String, List<Any?>>? = null, test: TestScope.() -> Unit = {}): Map<String, List<Any?>> {
        val registry = SaveableStateRegistry(saved) { true }
        var kept = emptyMap<String, List<Any?>>()
        runTest {
            val recomposer = Recomposer(coroutineContext)
            launch(AtOnce) { recomposer.runRecomposeAndApplyChanges() }
            val composition = Composition(NoNodes, recomposer)
            composition.setContent { CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { BringUpdateIntoView(asked.value, inView = { inView }, toTop = { toTop++ }) } }
            advanceUntilIdle()
            test()
            kept = registry.performSave()
            composition.dispose()
            recomposer.cancel()
        }
        return kept
    }
}
