package app.sideline.radio.ui.components

import android.util.Log
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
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

/** Above a list kept on screen after its refresh failed. A pull to refresh asks again, so no button. */
fun LazyListScope.refreshNotice(lastRefresh: LastRefresh) {
    when (lastRefresh) {
        LastRefresh.Ok -> Unit
        LastRefresh.Failed -> message(key = REFRESH_FAILED_KEY, text = REFRESH_FAILED)
    }
}

/** A quiet line where a list would be, such as "Loading the replays" or [REFRESH_FAILED]. */
fun LazyListScope.message(key: String, text: String) {
    item(key = key, contentType = "message") {
        BasicText(
            text,
            style = Sideline.type.label.copy(color = LocalMutedInk.current),
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 14.dp),
        )
    }
}

/** With nothing loaded to keep: what failed, and why on a card that tries again ([RetryCard]). */
fun LazyListScope.failure(what: String, reason: String, onRetry: () -> Unit) {
    message(key = "failure-what", text = what)
    item(key = "failure", contentType = "failure") { RetryCard(reason, onRetry, Modifier.padding(start = 12.dp, end = 12.dp, top = 16.dp)) }
}
