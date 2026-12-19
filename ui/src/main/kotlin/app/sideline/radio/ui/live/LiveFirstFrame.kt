package app.sideline.radio.ui.live

import android.content.Context
import androidx.compose.ui.unit.Dp
import app.sideline.radio.FIRST_ROWS
import app.sideline.radio.data.Matchup
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.FirstFrame
import app.sideline.radio.ui.FirstFrameEvent
import app.sideline.radio.ui.FirstFrameGate
import app.sideline.radio.ui.components.HERO_LOGO
import app.sideline.radio.ui.components.ROW_LOGO
import app.sideline.radio.ui.components.rowLogos
import app.sideline.radio.warm
import coil3.request.CachePolicy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// Live's part of the first-frame gate: which images its first frame shows, and the wait for them.

/** Images at the size a screen asks for them, square and not cropped. */
internal data class ListedImages(val urls: List<String>, val size: Dp)

/**
 * The images Live's first frame shows, as its selector lists them in [this]: the hero's logos, at the size it
 * asks for them, and the logos of the first [FIRST_ROWS] rows in Live's order under it, at theirs (the hero's game is
 * not among them). Asked for at those sizes, they are the requests the hero and the rows make, which the memory cache needs.
 */
internal fun Today.firstImages(): List<ListedImages> = listOf(
    ListedImages(hero?.rowLogos().orEmpty(), HERO_LOGO),
    ListedImages((mine + onAir + later + finished).asSequence().take(FIRST_ROWS).flatMap(Matchup::rowLogos).distinct().toList(), ROW_LOGO),
)

/** What Live composes of its selector's [this] while the gate is at [frame]: no rows of today until they may go up. */
internal fun LiveState.heldBy(frame: FirstFrame): LiveState = when (frame) {
    FirstFrame.Waiting -> copy(today = Load.Loading)
    FirstFrame.RowsUp, FirstFrame.Shown -> this
}

/**
 * While the gate is [FirstFrame.Waiting]: waits for [live], Live's selector, to have today's rows, then for [load] to
 * put the images they list ([firstImages]) in memory, for as long as [FirstFrameGate.rowsTimeLeft] gives, and lets
 * the rows up. The images go on loading past that, for the rows to find. With no copy of today's list kept on this
 * device ([keptToday] false) the rows wait for the network, so the launch screen is let go at once: the launch never
 * waits on the network.
 */
internal suspend fun FirstFrameGate.holdForRows(keptToday: suspend () -> Boolean, live: Flow<LiveState>, load: suspend (List<ListedImages>) -> Unit) {
    if (frame.value != FirstFrame.Waiting) return
    coroutineScope {
        val kept = withTimeoutOrNull(rowsTimeLeft()) { awaitRows(keptToday, live, load, loading = this@coroutineScope) }
        post(if (kept == false) FirstFrameEvent.ScreenShown else FirstFrameEvent.RowsReady)
    }
}

/**
 * Puts [images] in memory from this device only, each set beside the others, off the main thread, which is busy with
 * the first screen. An image not kept on this device, or that does not load, is left to the row that shows it, which
 * fetches it: with the image caches empty, the network would otherwise hold the launch screen to its cap.
 */
internal suspend fun Context.inMemory(images: List<ListedImages>, defaultDispatcher: CoroutineDispatcher = Dispatchers.Default) = withContext(defaultDispatcher) {
    images.forEach { set -> launch { warm(set.urls, set.size, set.size, crop = false, network = CachePolicy.DISABLED) } }
}

/** Whether the rows are to be waited for: false with no kept copy of today's list. Else waits for the rows and for [load] of their images, run in [loading]. */
private suspend fun awaitRows(
    keptToday: suspend () -> Boolean,
    live: Flow<LiveState>,
    load: suspend (List<ListedImages>) -> Unit,
    loading: CoroutineScope,
): Boolean {
    if (!keptToday()) return false
    val today = live.first { state -> state.today !is Load.Loading }.today
    // Launched in [loading], outside the wait, so that its end does not cancel them.
    (today as? Load.Loaded)?.value?.firstImages()?.let { images -> loading.launch { load(images) } }?.join()
    return true
}
