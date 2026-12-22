package app.sideline.radio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.scene.NavigationBackHandler
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.rememberNavigationEventState
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay
import app.sideline.radio.AppGraph
import app.sideline.radio.reminders.ExactAlarmsRoute
import app.sideline.radio.reminders.TipOffReminders
import app.sideline.radio.reminders.exactAlarmsEntries
import app.sideline.radio.ui.components.ControlIndication
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalSchoolColors
import app.sideline.radio.ui.components.LocalStatusStrip
import app.sideline.radio.ui.components.NoticeLine
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.components.SquareIndication
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.noticePlace
import app.sideline.radio.ui.components.schoolColorsOf
import app.sideline.radio.ui.components.statusStrip
import app.sideline.radio.ui.drive.DriveSwitchOver
import app.sideline.radio.ui.drive.driveEntries
import app.sideline.radio.ui.game.gameEntries
import app.sideline.radio.ui.listen.listenEntries
import app.sideline.radio.ui.live.liveEntries
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.ListenRoute
import app.sideline.radio.ui.nav.LiveRoute
import app.sideline.radio.ui.nav.NavigationState
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.nav.SearchRoute
import app.sideline.radio.ui.nav.Sheet
import app.sideline.radio.ui.nav.SheetSceneStrategy
import app.sideline.radio.ui.nav.rememberNavigationState
import app.sideline.radio.ui.player.MiniPlayer
import app.sideline.radio.ui.player.playerEntries
import app.sideline.radio.ui.podcasts.podcastsEntries
import app.sideline.radio.ui.search.searchEntries
import app.sideline.radio.ui.settings.settingsEntries
import app.sideline.radio.ui.teams.teamsEntries
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.flow.combine

private val TABS = listOf(
    Tab(LiveRoute, Icons.Radio, "Live"),
    Tab(SearchRoute, Icons.Search, "Search"),
    Tab(ListenRoute, Icons.Headphones, "Listen"),
)

/** kit.css's nav: 86 px less the 22 it leaves for the gesture bar, which the navigation bar's inset gives here. */
private val BAR_HEIGHT = 64.dp

private const val QUICK_FADE_MILLIS = 120
private val QUICK_FADE = fadeIn(tween(QUICK_FADE_MILLIS)) togetherWith fadeOut(tween(QUICK_FADE_MILLIS))
private val QUICK_TRANSITION: AnimatedContentTransitionScope<Scene<NavKey>>.() -> ContentTransform = { QUICK_FADE }

/** The field, the screens on it, the bottom bar and [notices]. Each feature adds its own screens. [gate] holds the launch screen for the first. */
@Composable
fun AppShell(app: AppGraph, notices: Notices, gate: FirstFrameGate) {
    val navigation = rememberNavigationState(LiveRoute, TABS.mapTo(LinkedHashSet()) { it.route })
    val navigator = remember(navigation) { Navigator(navigation) }
    val sheets = remember(navigation, navigator, notices) { SheetSceneStrategy(navigation, navigator, notices) }
    val sceneStrategies = remember(sheets) { listOf(sheets) }
    val entries = rememberEntries(app, navigator, notices, gate)
    val decoratedByTab = navigation.toDecoratedEntriesByTab(entries)
    val visitedTabs = rememberVisitedTabs(navigation)
    val focusManager = LocalFocusManager.current
    LaunchedEffect(navigation.topLevelRoute) {
        focusManager.clearFocus()
    }
    // A restored session can open on another screen, and the launch screen is held for Live only.
    if (navigation.current != LiveRoute) SideEffect { gate.post(FirstFrameEvent.ScreenShown) }
    DriveSwitchOver(app.car.name, app.bluetoothOutputs, navigator, driveShowing = navigation.current == DriveRoute)
    // Something to remind of: reminders switched on and a team starred.
    val remindersWanted = remember(app) { combine(app.settings.tipOffReminders, app.favorites.teams) { on, teams -> on && teams.isNotEmpty() } }
    TipOffReminders(remindersWanted, app.reminderStore, gate, offer = { navigator.navigate(ExactAlarmsRoute) })

    // A sheet, the player's too, goes over the bar and the mini player, which stay under it.
    val showBar = navigation.current != DriveRoute
    var chromeHeight by remember { mutableStateOf(0.dp) }

    // What a screen must keep clear at its bottom edge: the mini player, when shown, and the bar,
    // which float over the list. The bar's height includes the system inset.
    val bottomChrome = if (showBar) chromeHeight else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val statusBar = WindowInsets.statusBars
    val strip = remember { mutableStateOf<(() -> Wash)?>(null) }
    // Remembered as the compiler remembers a lambda written inline: a new one each composition would redraw the shell.
    val underStatusBar = remember(statusBar, strip) { Modifier.statusStrip(statusBar, strip) }
    // Read once here for every screen's washes, the sheets' too, and the mini player's colors.
    val schoolColors by remember(app) { schoolColorsOf(app.contentApi.schoolList) }.collectAsStateWithLifecycle(initialValue = emptyMap())

    Box(
        Modifier
            .fillMaxSize()
            .background(Sideline.colors.field)
            .then(underStatusBar),
    ) {
        // Every plain clickable under the shell, the sheets' too, whose windows take the locals with them.
        CompositionLocalProvider(LocalSchoolColors provides schoolColors, LocalIndication provides SquareIndication) {
            CompositionLocalProvider(LocalBottomChrome provides bottomChrome, LocalStatusStrip provides strip) {
                VisitedTabScreens(visitedTabs, navigation, navigator, decoratedByTab, sceneStrategies)
            }
            NoticesAndBar(app, navigation, navigator, notices, showBar, onChromeHeight = { chromeHeight = it })
        }
    }
}

/** The tabs opened so far, in the order they were first shown; the one on top is added as soon as it is. */
@Composable
private fun rememberVisitedTabs(navigation: NavigationState): List<NavKey> {
    val visited = remember { mutableStateListOf<NavKey>() }
    if (navigation.topLevelRoute !in visited) {
        visited.add(navigation.topLevelRoute)
    }
    return visited
}

/** Each tab in [visitedTabs] stays mounted, so switching tabs flips layout visibility instead of cold-composing its whole LazyColumn tree on every tap. */
@Composable
private fun VisitedTabScreens(
    visitedTabs: List<NavKey>,
    navigation: NavigationState,
    navigator: Navigator,
    decoratedByTab: Map<NavKey, List<NavEntry<NavKey>>>,
    sceneStrategies: List<SceneStrategy<NavKey>>,
) {
    Box(Modifier.fillMaxSize()) {
        for (tab in TABS) {
            if (tab.route !in visitedTabs) continue
            key(tab.route) {
                TabScreens(tab.route, navigation, navigator, decoratedByTab.getValue(tab.route), sceneStrategies)
            }
        }
    }
}

/** The notice at the top, and the mini player and bar, or the bare navigation-bar ground where [showBar] is off. */
@Composable
private fun BoxScope.NoticesAndBar(
    app: AppGraph,
    navigation: NavigationState,
    navigator: Navigator,
    notices: Notices,
    showBar: Boolean,
    onChromeHeight: (Dp) -> Unit,
) {
    // Just under the status bar. A sheet's window would hide it, so the sheet on top shows it instead.
    if (navigation.current !is Sheet) NoticeLine(notices, noticePlace())
    if (showBar) {
        MiniPlayerAndBar(app, navigation, navigator, onHeight = onChromeHeight)
    } else {
        // Drive's list, with no bar over it, is kept from showing through the navigation bar as the bar's is. Taps
        // and drags on it do not reach the rows it covers.
        NavigationBarGround(Modifier.align(Alignment.BottomCenter).pointerInput(Unit) {})
    }
}

private data class Tab(val route: NavKey, val icon: ImageVector, val label: String)

@Composable
private fun rememberEntries(app: AppGraph, navigator: Navigator, notices: Notices, gate: FirstFrameGate): (NavKey) -> NavEntry<NavKey> = remember(app, navigator, notices, gate) {
    entryProvider {
        liveEntries(app, navigator, notices, gate)
        listenEntries(app, navigator, notices)
        searchEntries(app, navigator, notices)
        gameEntries(app, navigator)
        // The school page, opened from Search; All shows and the show page, opened from Listen (a show also from the player).
        teamsEntries(app, navigator, notices)
        podcastsEntries(app, navigator)
        playerEntries(app, navigator)
        driveEntries(app, navigator)
        settingsEntries(app, navigator)
        exactAlarmsEntries(navigator)
    }
}

/** The screens of the tab at [route], with their own lifecycle and back handling. A tab not shown keeps them, laid out at no size. */
@Composable
private fun TabScreens(
    route: NavKey,
    navigation: NavigationState,
    navigator: Navigator,
    decorated: List<NavEntry<NavKey>>,
    sceneStrategies: List<SceneStrategy<NavKey>>,
) {
    val active = route == navigation.topLevelRoute
    val stack = navigation.backStacks.getValue(route)
    val sheetOnInactiveTab = !active && stack.lastOrNull() is Sheet && decorated.size > 1
    // An inactive tab must not keep a Dialog sheet window mounted over the active tab.
    val tabEntries = if (sheetOnInactiveTab) {
        decorated.dropLast(1)
    } else {
        decorated
    }
    val tabLifecycle = rememberTabLifecycleOwner(if (active) Lifecycle.State.RESUMED else Lifecycle.State.CREATED)
    val sceneState = rememberSceneState(
        entries = tabEntries,
        sceneStrategies = sceneStrategies,
        onBack = navigator::goBack,
    )
    val navigationEventState = rememberNavigationEventState(sceneState)
    if (active) {
        NavigationBackHandler(sceneState, navigationEventState, onBackCompleted = navigator::goBack)
        // Back from a non-start tab at its root lands on the start tab before leaving the app.
        BackHandler(enabled = route != navigation.startRoute && tabEntries.size == 1, onBack = navigator::goBack)
    }
    CompositionLocalProvider(LocalLifecycleOwner provides tabLifecycle) {
        Box(
            Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    if (!active) {
                        layout(0, 0) {}
                    } else {
                        val placeable = measurable.measure(constraints)
                        layout(width = placeable.width, height = placeable.height) { placeable.place(0, 0) }
                    }
                },
        ) {
            NavDisplay(
                sceneState = sceneState,
                navigationEventState = navigationEventState,
                // The library's default is a 700 ms cross-fade, which makes navigation feel slow.
                transitionSpec = QUICK_TRANSITION,
                popTransitionSpec = QUICK_TRANSITION,
            )
        }
    }
}

/** The mini player over the bottom bar, telling [onHeight] how tall the two are together. */
@Composable
private fun BoxScope.MiniPlayerAndBar(app: AppGraph, navigation: NavigationState, navigator: Navigator, onHeight: (Dp) -> Unit) {
    val density = LocalDensity.current
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .onSizeChanged { onHeight(with(density) { it.height.toDp() }) },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // On the bar, 6 dp in from each side: kit.css's .mini.
        MiniPlayer(
            app.core,
            app.clock,
            app.player,
            onOpen = { navigator.navigate(PlayerRoute) },
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        BottomBar(selected = navigation.topLevelRoute, onSelect = navigator::navigate)
    }
}

/**
 * Full-width bottom tab bar on the field under a hairline, opaque so a list scrolled under it does not show through:
 * kit.css's nav, 64 dp over the navigation bar, its tabs sharing the width.
 */
@Composable
private fun BottomBar(selected: NavKey, onSelect: (NavKey) -> Unit) {
    val colors = Sideline.colors
    // Block taps and drags on the bar's background from reaching list rows scrolled behind it.
    Column(Modifier.fillMaxWidth().pointerInput(Unit) {}) {
        Row(
            Modifier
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
            TABS.forEach { tab -> TabButton(tab, selected = tab.route == selected, onSelect) }
        }
        NavigationBarGround()
    }
}

/** The field under the navigation bar, whose three buttons the system shades without hiding a list scrolled under them. */
@Composable
private fun NavigationBarGround(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .background(Sideline.colors.field)
            .windowInsetsBottomHeight(WindowInsets.navigationBars),
    )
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
