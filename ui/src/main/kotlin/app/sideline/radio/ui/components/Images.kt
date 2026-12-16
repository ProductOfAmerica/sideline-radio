package app.sideline.radio.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Precision
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The sizes list images are shown at. Shared so that a warm-up, and the first frame's gate, ask for the same thing.

/**
 * The broadcast rows' logos, as they are asked for: the first frame's gate waits for them at this
 * size and the widget reads the same files from disk. A row draws a team's logo smaller, inside its badge; this
 * is the widget's 30 by 20 dp box, which a smaller file would leave blurred.
 */
val ROW_LOGO = 30.dp

/** A team page's logo inside its disc, and the teams' on Live's hero card: the first frame's gate waits for it at this size, and Search's warm-up loads it. */
val HERO_LOGO = 72.dp

// Images in lists load in three steps, the usual way for a long list:
// what is on screen first (a lazy list only asks for rows it shows), then the next few rows
// ahead of the scroll (PreloadImages, called by panelRows), and everything through Coil's
// memory cache and as small files on disk (see Thumbnail). A preloaded image and the one a row
// asks for must be the same request, size, scale and precision included, or the row waits
// anyway. Hence the one builder below.

fun listImage(context: Context, url: String, widthPx: Int, heightPx: Int, crop: Boolean): ImageRequest {
    val thumbnail = Thumbnail(url, widthPx, heightPx, crop)
    return ImageRequest.Builder(context)
        .data(thumbnail)
        // All three stated, so that a request made before any screen exists is the same cache
        // entry. Left out, a row's request takes its scale from the ContentScale and INEXACT,
        // one run with execute() takes FIT and EXACT, and for cropped art that is not square
        // the memory cache refuses either one's bitmap to the other.
        .size(width = widthPx, height = heightPx)
        .scale(thumbnail.scale)
        // The row scales the bitmap as it draws it.
        .precision(Precision.INEXACT)
        // A hardware bitmap costs a round trip to the graphics allocator, about 20 ms each and
        // one at a time (24 logos: 500 ms hardware, 35 ms software, measured 2026-12-05).
        .allowHardware(false)
        .build()
}

/**
 * A logo or piece of artwork in a list row, decoded at [width] by [height]. [contentScale] draws it
 * in the box [modifier] gives it, which may differ from the size it is decoded at. [onState] hears
 * each state of its load, as AsyncImage reports it.
 */
@Composable
fun ListImage(
    url: String?,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    crop: Boolean = false,
    contentScale: ContentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
    onState: ((AsyncImagePainter.State) -> Unit)? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = with(density) { width.roundToPx() }
    val heightPx = with(density) { height.roundToPx() }
    val model = remember(context, url, widthPx, heightPx, crop) {
        url?.let { listImage(context, it, widthPx, heightPx, crop) }
    }
    AsyncImage(
        model = model,
        contentDescription = null,
        contentScale = contentScale,
        modifier = modifier,
        onState = onState,
    )
}

/**
 * Fetches and decodes [urls] ahead of need off the main thread, so the rows that show them have
 * nothing to wait for. One at a time and in order: images a row on screen is asking for are never
 * queued behind these.
 */
@Composable
fun PreloadImages(urls: List<String>, width: Dp, height: Dp, crop: Boolean = false, defaultDispatcher: CoroutineDispatcher = Dispatchers.Default) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = with(density) { width.roundToPx() }
    val heightPx = with(density) { height.roundToPx() }
    LaunchedEffect(urls, widthPx, heightPx, crop) {
        withContext(defaultDispatcher) {
            val loader = SingletonImageLoader.get(context)
            urls.distinct().forEach { loader.execute(listImage(context, it, widthPx, heightPx, crop)) }
        }
    }
}
