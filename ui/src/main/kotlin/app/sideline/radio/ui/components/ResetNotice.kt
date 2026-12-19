package app.sideline.radio.ui.components

import androidx.compose.runtime.Composable

/** Said once, after a saved file could not be read and was reset: an [InfoLine] the listener dismisses. */
@Composable
fun ResetNotice(text: String, onDismiss: () -> Unit) {
    InfoLine(text, action = "Dismiss", onAction = onDismiss)
}
