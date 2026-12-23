package app.sideline.radio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/** Under this a window is short: Android's compact height, which a phone sideways is. */
private val SHORT_WINDOW = 480.dp

/** From this a window is wide: the tabs stand in a rail at its start side, and rows may stand in columns. */
private val WIDE_WINDOW = 600.dp

// What the size of the window decides, apart from drawing it.

internal fun isWide(window: DpSize): Boolean = window.width >= WIDE_WINDOW

internal fun isShort(window: DpSize): Boolean = window.height < SHORT_WINDOW

@Composable
internal fun wideWindow(): Boolean = isWide(LocalWindowInfo.current.containerDpSize)

/** Whether the window is too short to stack art over its controls, and wide enough to set them side by side. */
@Composable
internal fun shortAndWide(): Boolean {
    val window = LocalWindowInfo.current.containerDpSize
    return isShort(window) && isWide(window)
}

/** The controls' width of the [space] they share with the art beside them: half, but never under [least], under which their buttons shrink. */
internal fun controlsBeside(space: Int, least: Int): Int = maxOf(space - space / 2, least)

/** The window's width. */
@Composable
internal fun windowWidth(): Dp = LocalWindowInfo.current.containerDpSize.width
