package app.sideline.radio.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.components.wideWindow
import app.sideline.radio.ui.nav.NavigationState
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.player.MINI_INSET
import app.sideline.radio.ui.player.MiniPlace
import app.sideline.radio.ui.player.miniHeight

/** Clear around the mini player in a wide window, where it stands on no bar. */
private val MINI_CLEAR = 8.dp

/**
 * What of the window floats over the screens: how much they keep clear at their [bottom] edge and for the [rail] at their
 * start, and where the [mini] player stands.
 */
internal data class ShellChrome(val bottom: Dp, val rail: Dp, val mini: MiniPlace)

/**
 * The shell's chrome, with the mini player while something is [loaded]. A narrow window has the tabs' bar at its bottom,
 * the mini player on it. A wide one has the rail instead, and the mini player beside it, clear of the bottom edge. The
 * bottom includes the system's inset.
 */
@Composable
internal fun shellChrome(loaded: Boolean): ShellChrome {
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val mini = if (loaded) with(LocalDensity.current) { miniHeight() } else 0.dp
    if (!wideWindow()) {
        return ShellChrome(bottom = BAR_HEIGHT + navigationBar + mini, rail = 0.dp, mini = MiniPlace(start = MINI_INSET, end = MINI_INSET, under = BAR_HEIGHT))
    }
    val clear = if (loaded) MINI_CLEAR * 2 else 0.dp
    return ShellChrome(bottom = navigationBar + mini + clear, rail = RAIL_WIDTH, mini = MiniPlace(start = RAIL_WIDTH + MINI_CLEAR, end = MINI_CLEAR, under = MINI_CLEAR))
}

/** A tap on the tab of [route]. While the player is open it would change the screen it covers, so it does nothing. */
internal fun tapTab(route: NavKey, navigation: NavigationState, navigator: Navigator) {
    if (!navigation.playerOpen) navigator.navigate(route)
}
