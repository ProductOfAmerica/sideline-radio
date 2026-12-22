package app.sideline.radio.ui.components

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Told of what the listener does that can leave their place in the app as it was: a Back, or typing. The shell sets it;
 * presses reach it through the [DoubleTapGuard].
 */
val LocalListenerActed = staticCompositionLocalOf<() -> Unit> { {} }
