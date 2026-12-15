package app.sideline.radio

import android.content.Context
import androidx.compose.ui.unit.Dp
import app.sideline.radio.ui.components.listImage
import app.sideline.radio.ui.listen.warmListen
import app.sideline.radio.ui.search.warmSearch
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

// Right after the first frame, the first rows of the other tabs are put in memory, so they are there before the
// listener taps one. Live's own first rows are the first-frame gate's (ui/live/LiveFirstFrame.kt).

/** How many of Live's first rows have their logos in memory for its first frame. Search's warm-up counts from it. */
internal const val FIRST_ROWS = 12

/** Does it for the tabs other than Live, each in its own package. Nothing waits on this. */
suspend fun AppGraph.warmOtherTabs() {
    warmSearch()
    warmListen()
}

internal suspend fun Context.warm(urls: List<String>, width: Dp, height: Dp, crop: Boolean, network: CachePolicy) {
    val density = resources.displayMetrics.density
    val widthPx = Math.round(width.value * density)
    val heightPx = Math.round(height.value * density)
    val loader = SingletonImageLoader.get(this)
    coroutineScope {
        urls.distinct().map { url ->
            // An image that does not load is left to the row that shows it.
            async { loader.execute(listImage(this@warm, url, widthPx, heightPx, crop).newBuilder().networkCachePolicy(network).build()) }
        }.awaitAll()
    }
}
