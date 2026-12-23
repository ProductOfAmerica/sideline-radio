package app.sideline.radio.reminders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.OutlineButton
import app.sideline.radio.ui.components.PrimaryPill
import app.sideline.radio.ui.theme.Sideline

/** What a sheet the app raises by itself offers: [title], what it is for, and the two ways to answer. */
@Composable
internal fun OfferSheet(title: String, line: String, accept: String, onAccept: () -> Unit, onDecline: () -> Unit) {
    val colors = Sideline.colors
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = LocalBottomChrome.current + 16.dp),
    ) {
        BasicText(title, style = Sideline.type.bigHead.copy(color = colors.ink), modifier = Modifier.semantics { heading() })
        BasicText(line, style = Sideline.type.body.copy(color = colors.secondary, fontSize = 14.sp), modifier = Modifier.padding(top = 10.dp))
        // Accepting is the primary action, so the one filled; both buttons are 48 dp tall.
        // Each is one line in half the sheet, so [accept] is a short word that fits there at the largest text size.
        Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlineButton("Not now", onDecline, Modifier.weight(1f).height(48.dp), wide = true)
            PrimaryPill(accept, onAccept, Modifier.weight(1f).height(48.dp), wide = true)
        }
    }
}
