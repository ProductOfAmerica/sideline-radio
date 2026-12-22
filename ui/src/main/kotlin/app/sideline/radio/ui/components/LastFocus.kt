package app.sideline.radio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

/** Provided over the screens alone: null in the player's card and in a sheet's window, which focus does not go back to. */
internal val LocalLastFocus = staticCompositionLocalOf<LastFocus?> { null }

/** The row or button of the screens that last had focus, for the shell to give it back when the player closes. */
internal class LastFocus {
    var requester: FocusRequester? = null
}

/**
 * For what opens the player, ahead of its clickable: keeps it as the screens' last focused. Compose's own saving of a
 * focused child does not find a row in a list again.
 */
@Composable
internal fun Modifier.keptFocus(): Modifier {
    val last = LocalLastFocus.current
    val requester = remember { FocusRequester() }
    return focusRequester(requester).onFocusChanged { if (it.isFocused) last?.requester = requester }
}
