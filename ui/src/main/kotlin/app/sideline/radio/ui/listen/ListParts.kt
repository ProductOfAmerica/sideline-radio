package app.sideline.radio.ui.listen

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sideline.radio.lists.Older
import app.sideline.radio.lists.Paged
import app.sideline.radio.ui.components.OutlineButton
import app.sideline.radio.ui.components.RetryLine
import app.sideline.radio.ui.components.failedMessage

private const val OLDER_KEY = "older"

// What Listen's lists and the pages opened from them put under their rows.

/**
 * Under a paged list: Load older while there may be more, and what the last ask came to; [failed]
 * says what could not be loaded. Nothing once the list is whole. While [refreshing] (a pull to refresh
 * asking for the first page again), Load older is shown dimmed and does nothing ([Paged.canLoadOlder]).
 */
internal fun LazyListScope.loadOlder(older: Older, refreshing: Boolean, failed: String, onOlder: () -> Unit) {
    when (older) {
        Older.Available -> item(key = OLDER_KEY) { OlderButton("Load older", onOlder, enabled = !refreshing) }

        // In the same place, so the list does not move; quiet, as a tap changes nothing until the page is in.
        Older.Loading -> item(key = OLDER_KEY) { OlderButton("Loading", onOlder, enabled = false) }

        // A refresh that answers clears the failure (OlderEvent.Refreshed), so its Try again waits for it.
        is Older.Failed -> if (refreshing) {
            item(key = OLDER_KEY) { OlderButton("Load older", onOlder, enabled = false) }
        } else {
            failedMessage(key = "older-what", text = failed)
            item(key = "older-failure") { RetryLine(older.reason, onOlder) }
        }

        Older.Ended -> Unit
    }
}

/** A wide outline button across the list, kit.js's loadOlder: 10 dp over and 4 under. */
@Composable
private fun OlderButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    OutlineButton(text, onClick, Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp), wide = true, enabled = enabled)
}
