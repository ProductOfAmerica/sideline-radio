package app.sideline.radio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.components.ControlIndication
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.PlacedWhile
import app.sideline.radio.ui.player.PlayerMotion
import app.sideline.radio.ui.theme.Sideline

/** kit.css's nav: 86 px less the 22 it leaves for the gesture bar, which the navigation bar's inset gives here. */
internal val BAR_HEIGHT = 64.dp

/** One of the bar's tabs: the [route] it switches to, under its [icon] and [label]. */
internal data class Tab(val route: NavKey, val icon: ImageVector, val label: String)

/** The bar of [tabs] at the bottom, over the player's card as it moves, and not placed under an open player at rest. */
@Composable
internal fun BoxScope.TabBar(motion: PlayerMotion, tabs: List<Tab>, selected: NavKey, onSelect: (NavKey) -> Unit) {
    PlacedWhile({ !motion.covering }, Modifier.align(Alignment.BottomCenter)) {
        val navigationBar = WindowInsets.navigationBars
        // Out of the card's way as it opens, its top the card's bottom edge all the way, and in under the ground at the
        // system's bar, which stays: the tabs would show through the shade over three buttons.
        val away = Modifier.graphicsLayer { translationY = motion.progress * (size.height + navigationBar.getBottom(this)) }
        BottomBar(tabs, selected, onSelect, away)
    }
}

/** The field under the navigation bar, whose three buttons the system shades without hiding a list scrolled under them. */
@Composable
internal fun NavigationBarGround(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .background(Sideline.colors.field)
            .windowInsetsBottomHeight(WindowInsets.navigationBars),
    )
}

/**
 * Full-width bottom tab bar on the field under a hairline, opaque so a list scrolled under it does not show through:
 * kit.css's nav, 64 dp over the navigation bar, its tabs sharing the width. [row] moves the tabs, not the ground under
 * them.
 */
@Composable
private fun BottomBar(tabs: List<Tab>, selected: NavKey, onSelect: (NavKey) -> Unit, row: Modifier) {
    val colors = Sideline.colors
    // Block taps and drags on the bar's background from reaching list rows scrolled behind it.
    Column(Modifier.fillMaxWidth().pointerInput(Unit) {}) {
        Row(
            row
                .fillMaxWidth()
                .drawBehind {
                    drawRect(colors.field)
                    drawRect(colors.hairline, size = size.copy(height = 1.dp.toPx()))
                }
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                .height(BAR_HEIGHT)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab -> TabButton(tab, selected = tab.route == selected, onSelect) }
        }
        NavigationBarGround()
    }
}

@Composable
private fun RowScope.TabButton(tab: Tab, selected: Boolean, onSelect: (NavKey) -> Unit) {
    val colors = Sideline.colors
    val tint = if (selected) colors.ink else colors.secondary
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .selectable(selected = selected, interactionSource = null, indication = ControlIndication, role = Role.Tab, onClick = { onSelect(tab.route) }),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(tab.icon, tint, Modifier.size(22.dp))
        BasicText(tab.label, style = Sideline.type.tab.copy(color = tint), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
