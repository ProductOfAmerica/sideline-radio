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
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

class TonightWidgetReceiver : GlanceAppWidgetReceiver() {
    // Android makes the receiver and asks it for the widget, so there is no wiring to build it in.
    @Suppress("ConstructionOutsideRoot")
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
        val maxRows = mostRows(context)
        app.core.post(WidgetEvent.Asked(maxRows))
        coroutineScope {
            // Followed here, not in the content, which runs once for each size the launcher asks for: one draw is one
            // bitmap per logo however many layouts show it. Followed too because an update to a session still running
            // recomposes it without calling provideGlance again.
            val logos = Logos { url -> logo(context, url) }
            val draws = app.core.state.mapNotNull { state -> state.widget.drawn }.distinctUntilChanged()
                .map { drawn -> WidgetDraw(drawn.content, drawn.at, app.clock.zone(), drawn.scores, drawn.playing, logos.of(fitting(drawn.content, maxRows))) }
                .flowOn(defaultDispatcher)
                .stateIn(this)
            provideContent { Widget(draws.collectAsState().value, onRows = { rows -> app.core.post(WidgetEvent.Showed(rows)) }) }
        }
    }
}

/**
 * One draw: what to list as of [now], the [zone] its times are written in, whether to show scores, the broadcast
 * [playing] (null for none), whose row shows the pause button, and the logos found on this device by URL.
 */
internal data class WidgetDraw(val content: WidgetContent, val now: Instant, val zone: TimeZone, val scores: Boolean, val playing: String?, val logos: Map<String, Bitmap>)

/** The rows of [content] that any widget could show, [maxRows] of them at most. */
private fun fitting(content: WidgetContent, maxRows: Int): List<Matchup> = when (content) {
    WidgetContent.NothingSaved, WidgetContent.OutOfDate, WidgetContent.NothingOn -> emptyList()
    is WidgetContent.Rows -> content.rows.take(maxRows)
}

/**
 * The logos one session drew last, by URL: each draw loads those of its rows not loaded yet, one not on the device again
 * at each draw, and keeps only its own.
 */
private class Logos(private val find: suspend (String) -> Bitmap?) {
    private var loaded: Map<String, Bitmap> = emptyMap()

    suspend fun of(rows: List<Matchup>): Map<String, Bitmap> {
        val urls = rows.flatMap(Matchup::rowLogos).distinct()
        loaded = urls.mapNotNull { url -> (loaded[url] ?: find(url))?.let { bitmap -> url to bitmap } }.toMap()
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
