package app.sideline.radio.ui.listen

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sideline.radio.lists.Older
import app.sideline.radio.lists.Paged
import app.sideline.radio.ui.components.PillButton
import app.sideline.radio.ui.components.RetryCard
import app.sideline.radio.ui.components.message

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

        // In the same place, so the list does not move; a tap changes nothing until the page is in.
        Older.Loading -> item(key = OLDER_KEY) { OlderButton("Loading", onOlder) }

        // A refresh that answers clears the failure (OlderEvent.Refreshed), so its Try again waits for it.
        is Older.Failed -> if (refreshing) {
            item(key = OLDER_KEY) { OlderButton("Load older", onOlder, enabled = false) }
        } else {
            message(key = "older-what", text = failed)
            item(key = "older-failure") { RetryCard(older.reason, onOlder, Modifier.padding(start = 12.dp, end = 12.dp, top = 16.dp)) }
        }

        Older.Ended -> Unit
    }
}

/** The spec's wide quiet button: a ringed pill across the list, 10 dp under its panel as the spec spaces panels. */
@Composable
private fun OlderButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    PillButton(text, onClick, Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp).fillMaxWidth(), enabled = enabled)
}
