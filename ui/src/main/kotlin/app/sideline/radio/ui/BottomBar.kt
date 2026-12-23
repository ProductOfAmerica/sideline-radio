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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.ui.components.ControlIndication
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.PlacedWhile
import app.sideline.radio.ui.components.sideInsets
import app.sideline.radio.ui.components.wholeWords
import app.sideline.radio.ui.components.wideWindow
import app.sideline.radio.ui.player.PlayerMotion
import app.sideline.radio.ui.theme.Sideline

/** kit.css's nav: 86 px less the 22 it leaves for the gesture bar, which the navigation bar's inset gives here. */
internal val BAR_HEIGHT = 64.dp

/** The rail's width past the system's inset at the start side, its hairline included. */
internal val RAIL_WIDTH = 84.dp

private val RAIL_TAB_WIDTH = 68.dp
private val RAIL_TAB_HEIGHT = 60.dp
private val RAIL_TAB_GAP = 10.dp
private val RAIL_TAB_CORNER = 14.dp

/** Under the chosen tab of the rail: white at 9 percent. */
private val RAIL_CHOSEN = Color(0x17FFFFFF)

/** How much of the field lies under the rail: a wash shows faintly through, and the unchosen tabs' grey still reads. */
private const val RAIL_GROUND_ALPHA = 0.75f

/** One of the bar's tabs: the [route] it switches to, under its [icon] and [label]. */
internal data class Tab(val route: NavKey, val icon: ImageVector, val label: String)

/**
 * The bar of [tabs] at the bottom of a narrow window, over the player's card as it moves, and not placed under an open
 * player at rest. A wide window has [TabRail] instead.
 */
@Composable
internal fun BoxScope.TabBar(motion: PlayerMotion, tabs: List<Tab>, selected: NavKey, onSelect: (NavKey) -> Unit) {
    if (wideWindow()) return
    PlacedWhile({ !motion.covering }, Modifier.align(Alignment.BottomCenter)) {
        val navigationBar = WindowInsets.navigationBars
        // Out of the card's way as it opens, its top the card's bottom edge all the way, and in under the ground at the
        // system's bar, which stays: the tabs would show through the shade over three buttons.
        val away = Modifier.graphicsLayer { translationY = motion.progress * (size.height + navigationBar.getBottom(this)) }
        BottomBar(tabs, selected, onSelect, away)
    }
}

/**
 * A wide window's tabs, in a rail at its start side where a narrow one has its bar: the tabs centred, a hairline at its
 * edge, and a ground the screens' washes show faintly through.
 */
@Composable
internal fun TabRail(tabs: List<Tab>, selected: NavKey, onSelect: (NavKey) -> Unit, modifier: Modifier = Modifier) {
    if (!wideWindow()) return
    val hairline = Sideline.colors.hairline
    val ground = Sideline.colors.field.copy(alpha = RAIL_GROUND_ALPHA)
    Column(
        modifier
            .fillMaxHeight()
            // Before the inset's padding, so that it is covered too.
            .drawBehind { drawRect(ground) }
            // Block taps and drags on the rail from reaching a list under it.
            .pointerInput(Unit) {}
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
            .width(RAIL_WIDTH)
            .drawBehind { drawRect(hairline, topLeft = Offset(x = size.width - 1.dp.toPx(), y = 0f), size = Size(width = 1.dp.toPx(), height = size.height)) }
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(RAIL_TAB_GAP, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        tabs.forEach { tab -> RailButton(tab, selected = tab.route == selected, onSelect) }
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
                .windowInsetsPadding(sideInsets)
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
    val tint = if (selected) colors.ink else colors.unchosenTab
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .selectable(selected = selected, interactionSource = null, indication = ControlIndication, role = Role.Tab, onClick = { onSelect(tab.route) }),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TabContent(tab, tint)
    }
}

@Composable
private fun RailButton(tab: Tab, selected: Boolean, onSelect: (NavKey) -> Unit) {
    val colors = Sideline.colors
    val tint = if (selected) colors.ink else colors.unchosenTab
    Column(
        Modifier
            .width(RAIL_TAB_WIDTH)
            .heightIn(min = RAIL_TAB_HEIGHT)
            .then(if (selected) Modifier.drawBehind { drawRoundRect(RAIL_CHOSEN, cornerRadius = CornerRadius(RAIL_TAB_CORNER.toPx())) } else Modifier)
            .selectable(selected = selected, interactionSource = null, indication = ControlIndication, role = Role.Tab, onClick = { onSelect(tab.route) })
            .padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TabContent(tab, tint)
    }
}

/** A tab's icon over its label, which is drawn smaller rather than cut where it is too long for the tab. */
@Composable
private fun TabContent(tab: Tab, tint: Color) {
    val style = Sideline.type.tab.copy(color = tint)
    Icon(tab.icon, tint, Modifier.size(22.dp))
    BasicText(tab.label, style = style, maxLines = 1, autoSize = wholeWords(style))
}
