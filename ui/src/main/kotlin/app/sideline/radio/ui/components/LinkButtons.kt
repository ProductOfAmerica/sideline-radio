package app.sideline.radio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline

/**
 * Each of [links] as a button with the outward arrow, two to a row, a lone one keeping its half, as the spec draws a
 * game's and a show's links. [onLink] gets the address.
 */
@Composable
fun LinkButtons(links: List<LabeledLink>, onLink: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        links.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (label, url) -> LinkButton(label, onClick = { onLink(url) }, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** One of [LinkButtons]' links: what its button says, and the address it opens. */
data class LabeledLink(val label: String, val url: String)

@Composable
private fun LinkButton(label: String, onClick: () -> Unit, modifier: Modifier) {
    val colors = Sideline.colors
    Row(
        modifier
            .heightIn(min = TOUCH_TARGET)
            .background(colors.inner, ControlShape)
            .clickable(interactionSource = null, indication = ControlIndication, role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, style = Sideline.type.label.copy(color = colors.ink))
        Spacer(Modifier.width(6.dp))
        Icon(Icons.ExternalLink, colors.secondary, Modifier.size(14.dp))
    }
}
