package app.sideline.radio.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.collectAsState
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import app.sideline.radio.AppGraph
import app.sideline.radio.core.WidgetEvent
import app.sideline.radio.data.Matchup
import app.sideline.radio.lists.WidgetContent
import app.sideline.radio.ui.components.ROW_LOGO
import app.sideline.radio.ui.components.listImage
import app.sideline.radio.ui.components.rowLogos
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.SuccessResult
import coil3.toBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlin.time.Instant

class TonightWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TonightWidget()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        // A session still running is only recomposed by the update, so its rows are made again at this time first.
        (context.applicationContext as AppGraph).core.post(WidgetEvent.Asked(mostRows(context)))
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        (context.applicationContext as AppGraph).core.post(WidgetEvent.Removed)
    }
}

/** Today's broadcasts on the home screen, the listener's teams first and finished games last, as many as fit. */
class TonightWidget(private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default) : GlanceAppWidget() {

    // How many rows fit depends on the height, so each size gets its own layout.
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as AppGraph
        val fits = mostRows(context)
        app.core.post(WidgetEvent.Asked(fits))
        coroutineScope {
            // Followed here, not in the content, which runs once for each size the launcher asks for: one draw is one
            // bitmap per logo however many layouts show it. Followed too because an update to a session still running
            // recomposes it without calling provideGlance again.
            val logos = Logos(context)
            val shown = app.core.state.mapNotNull { state -> state.widget.drawn }.distinctUntilChanged()
                .map { drawn -> Shown(drawn.content, drawn.at, drawn.scores, logos.of(fitting(drawn.content, fits))) }
                .flowOn(defaultDispatcher)
                .stateIn(this)
            provideContent { Widget(shown.collectAsState().value, onRows = { rows -> app.core.post(WidgetEvent.Showed(rows)) }) }
        }
    }
}

/** One draw: what to list as of [now], whether to show scores, and the logos found on this device by URL. */
internal data class Shown(val content: WidgetContent, val now: Instant, val scores: Boolean, val logos: Map<String, Bitmap>)

/** The rows of [content] that any widget could show, [fits] of them at most. */
private fun fitting(content: WidgetContent, fits: Int): List<Matchup> = when (content) {
    WidgetContent.NothingSaved, WidgetContent.OutOfDate, WidgetContent.NothingOn -> emptyList()
    is WidgetContent.Rows -> content.rows.take(fits)
}

/**
 * The logos one session drew last, by URL: each draw loads those of its rows not loaded yet, one not on the device again
 * at each draw, and keeps only its own.
 */
private class Logos(private val context: Context) {
    private var loaded: Map<String, Bitmap> = emptyMap()

    suspend fun of(rows: List<Matchup>): Map<String, Bitmap> {
        val urls = rows.flatMap(Matchup::rowLogos).distinct()
        loaded = buildMap { urls.forEach { url -> (loaded[url] ?: logo(context, url))?.let { bitmap -> put(url, bitmap) } } }
        return loaded
    }
}

/**
 * The logo at [url] if it is already on this device: the small copy Live's rows made (see Thumbnail), asked for at the
 * same size so it is the same file. Never from the network.
 */
private suspend fun logo(context: Context, url: String): Bitmap? {
    val sizePx = Math.round(ROW_LOGO.value * context.resources.displayMetrics.density)
    val request = listImage(context, url, sizePx, sizePx, crop = false).newBuilder()
        .networkCachePolicy(CachePolicy.DISABLED)
        // Not kept in memory: an old thumbnail read while no screen is attached is not made
        // again (Hosts.remakesOldFiles), and a copy in memory would keep Live's rows, should
        // a screen follow, from asking for the file and so making it again. For the
        // same reason ThumbnailFetcher refuses an old one to a load that would keep it, so
        // without this the widget would lose its old logos there.
        .memoryCachePolicy(CachePolicy.READ_ONLY)
        .build()
    return when (val result = SingletonImageLoader.get(context).execute(request)) {
        is SuccessResult -> result.image.toBitmap()

        // Not shown in the app yet, so not on the device: the badge stays empty.
        is ErrorResult -> null
    }
}
