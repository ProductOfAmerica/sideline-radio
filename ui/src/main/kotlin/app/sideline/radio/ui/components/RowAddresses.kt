package app.sideline.radio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlin.time.Duration.Companion.milliseconds

/** Provided over the screens alone. */
internal val LocalRowAddresses = staticCompositionLocalOf<RowAddresses?> { null }

private val SETTLED = 250.milliseconds

/** Addresses on the way to the replays and episodes whose rows are on screen, one of which a tap could start next. */
internal class RowAddresses {
    // One entry for each row, so that an address stays while any row of it does.
    private val shown = mutableStateListOf<String>()

    /**
     * All of them, once no row has come or gone for [SETTLED], so that nothing is asked of the servers of a list flung past.
     * None while something is over the rows, which are then not [uncovered].
     */
    @OptIn(FlowPreview::class)
    fun tappable(uncovered: Flow<Boolean>): Flow<Set<String>> {
        val settled = snapshotFlow { shown.toSet() }.debounce(SETTLED)
        return combine(settled, uncovered) { addresses, open -> if (open) addresses else emptySet() }
    }

    fun add(address: String) {
        shown += address
    }

    fun remove(address: String) {
        shown -= address
    }
}

/** Counts [address] among [LocalRowAddresses] while the row this is called from is on screen. */
@Composable
internal fun RowAddress(address: String) {
    val rows = LocalRowAddresses.current ?: return
    // By lifecycle: a tab left stays composed.
    LifecycleStartEffect(rows, address) {
        rows.add(address)
        onStopOrDispose { rows.remove(address) }
    }
}
