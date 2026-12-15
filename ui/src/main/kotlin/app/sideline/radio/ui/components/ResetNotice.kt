package app.sideline.radio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline

/** Said once, after a saved file could not be read and was reset: a [PanelNotice] the listener dismisses. */
@Composable
fun ResetNotice(text: String, onDismiss: () -> Unit) {
    PanelNotice(text, "Dismiss", onDismiss)
}

/**
 * [text] and one button, [action]: a panel, as the spec's frames 21 and 22 draw it. Whatever is above it leaves the
 * gap; it leaves the one below.
 */
@Composable
fun PanelNotice(text: String, action: String, onAction: () -> Unit) {
    val colors = Sideline.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
            // The corners of panelRows' panels.
            .background(colors.panel, CardShape)
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text,
            style = Sideline.type.small.copy(color = colors.ink),
            modifier = Modifier.weight(1f).padding(vertical = 4.dp),
        )
        PillButton(action, onAction, Modifier.padding(start = 8.dp), fill = colors.inner)
    }
}
