package app.sideline.radio.ui.components

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.reasonFor
import app.sideline.radio.rules.requestFailure
import app.sideline.radio.ui.theme.Sideline
import java.io.IOException

/** Shared with drive mode, which says it in its own larger type. */
const val REFRESH_FAILED = "Could not refresh. This list may be out of date."
const val REFRESH_FAILED_KEY = "refresh-failed"

private const val TAG = "SidelineLoad"

/** Runs [fetch]. The API layer reports every failure to fetch or read a response as [IOException]. */
suspend fun <T> load(fetch: suspend () -> T): LoadEvent<T> = try {
    LoadEvent.Arrived(fetch())
} catch (exception: IOException) {
    LoadEvent.LoadFailed(failureReason(exception))
}

/** [reasonFor] [exception], whose technical message goes to the log instead of the screen. */
fun failureReason(exception: IOException): String {
    Log.w(TAG, "A request failed", exception)
    return reasonFor(requestFailure(exception))
}

/** Has a screen reader say what is in it, politely, as it appears. */
fun Modifier.announced(): Modifier = semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }

/** Above a list kept on screen after its refresh failed. A pull to refresh asks again, so no button. */
fun LazyListScope.refreshNotice(lastRefresh: LastRefresh) {
    when (lastRefresh) {
        LastRefresh.Ok -> Unit
        LastRefresh.Failed -> item(key = REFRESH_FAILED_KEY, contentType = "info") { InfoLine(REFRESH_FAILED, Modifier.announced()) }
    }
}

/** A quiet line where a list would be, such as "Loading the replays": kit.css's .msg. */
fun LazyListScope.message(key: String, text: String) {
    item(key = key, contentType = "message") { MessageLine(text) }
}

/** A [message] saying what could not be loaded, which a screen reader is told of. */
fun LazyListScope.failedMessage(key: String, text: String) {
    item(key = key, contentType = "message") { MessageLine(text, Modifier.announced()) }
}

/** With nothing loaded to keep: what failed, and why beside a button that tries again ([RetryLine]). */
fun LazyListScope.failure(what: String, reason: String, onRetry: () -> Unit) {
    failedMessage(key = "failure-what", text = what)
    item(key = "failure", contentType = "failure") { RetryLine(reason, onRetry) }
}

/** [text] as a quiet line on the field: kit.css's .msg. */
@Composable
fun MessageLine(text: String, modifier: Modifier = Modifier) {
    BasicText(text, style = Sideline.type.message.copy(color = LocalMutedInk.current), modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp))
}

/** Why something could not load, [reason], and an outline "Try again" that calls [onRetry]: kit.css's .retry. */
@Composable
fun RetryLine(reason: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val style = Sideline.type.body.copy(color = Sideline.colors.ink, fontWeight = FontWeight.Bold)
    BesideOrUnder(
        style.fontSize,
        gap = 12.dp,
        under = Alignment.Start,
        modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 10.dp),
        end = { OutlineButton("Try again", onRetry, size = OutlineSize.Small) },
    ) {
        BasicText(reason, style = style, autoSize = wholeWords(style))
    }
}

/**
 * [text] after an info mark, with an outline [action] that calls [onAction] when given ("Dismiss"): kit.css's .notice,
 * for what on screen may be out of date or was reset.
 */
@Composable
fun InfoLine(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    val colors = Sideline.colors
    Row(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Info, colors.secondary, Modifier.size(18.dp))
        val style = Sideline.type.notice.copy(color = colors.mutedOnWash)
        BesideOrUnder(
            style.fontSize,
            gap = 12.dp,
            under = Alignment.Start,
            Modifier.weight(1f),
            end = { action?.let { OutlineButton(it, onAction, size = OutlineSize.Small) } },
        ) {
            BasicText(text, style = style, autoSize = wholeWords(style))
        }
    }
}
