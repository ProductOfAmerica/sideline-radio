package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Each of [links] as an outline pill with the outward arrow, side by side and onto another line when they do not fit:
 * kit.js's links(), as a game's and a show's links. [onLink] gets the address.
 */
@Composable
fun LinkButtons(links: List<LabeledLink>, onLink: (String) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        links.forEach { (label, url) -> OutlineButton(label, onClick = { onLink(url) }, trailingIcon = Icons.ExternalLink) }
    }
}

/** One of [LinkButtons]' links: what its button says, and the address it opens. */
data class LabeledLink(val label: String, val url: String)
