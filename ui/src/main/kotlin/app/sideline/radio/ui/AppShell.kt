package app.sideline.radio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.scene.NavigationBackHandler
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.rememberNavigationEventState
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay
import app.sideline.radio.AppGraph
import app.sideline.radio.Arrival
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.reminders.exactAlarmsEntries
import app.sideline.radio.ui.components.DoubleTapGuard
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LastFocus
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalDoubleTapGuard
import app.sideline.radio.ui.components.LocalLastFocus
import app.sideline.radio.ui.components.LocalListenerActed
import app.sideline.radio.ui.components.LocalRail
import app.sideline.radio.ui.components.LocalSchoolColors
import app.sideline.radio.ui.components.NoticeLine
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.components.NoticingUriHandler
import app.sideline.radio.ui.components.SquareIndication
import app.sideline.radio.ui.components.ignoringSecondTaps
import app.sideline.radio.ui.components.noticePlace
import app.sideline.radio.ui.components.schoolColorsOf
import app.sideline.radio.ui.components.wideWindow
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
import app.sideline.radio.ui.player.MINI_HEIGHT
import app.sideline.radio.ui.player.MINI_INSET
import app.sideline.radio.ui.player.MiniPlace
import app.sideline.radio.ui.player.PlayerMotion
import app.sideline.radio.ui.player.PlayerPage
import app.sideline.radio.ui.player.PlayerPlace
import app.sideline.radio.ui.player.PlayerSurface
import app.sideline.radio.ui.player.StatusAnnouncer
import app.sideline.radio.ui.player.collectPlaying
import app.sideline.radio.ui.player.playerEntries
import app.sideline.radio.ui.player.rememberPlayerMotion
import app.sideline.radio.ui.podcasts.podcastsEntries
import app.sideline.radio.ui.search.searchEntries
import app.sideline.radio.ui.settings.settingsEntries
import app.sideline.radio.ui.teams.teamsEntries
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.flow.Flow

/** Clear around the mini player in a wide window, where it stands on no bar. */
private val MINI_CLEAR = 8.dp

private val TABS = listOf(
    Tab(LiveRoute, Icons.Radio, "Live"),
    Tab(SearchRoute, Icons.Search, "Search"),
    Tab(ListenRoute, Icons.Headphones, "Listen"),
)

/**
 * The field, the screens on it, the player's card over them, the tabs and [notices]: the tabs in a bar at the bottom, or
 * in a wide window in a rail at the start side, under the card. Each feature adds its own screens. [gate] holds the
 * launch screen for the first. [arrivals] is what taps from outside the app ask to see.
 */
@Composable
fun AppShell(app: AppGraph, notices: Notices, gate: FirstFrameGate, arrivals: Flow<Arrival>) {
    val navigation = rememberNavigationState(LiveRoute, TABS.mapTo(LinkedHashSet()) { it.route })
    val navigator = remember(navigation) { Navigator(navigation) }
    val sheets = remember(navigation, navigator, notices) { SheetSceneStrategy(navigation, navigator, notices) }
    val sceneStrategies = remember(sheets) { listOf(sheets) }
    val entries = rememberEntries(app, navigator, notices, gate)
    val decoratedByTab = navigation.toDecoratedEntriesByTab(entries)
    val visitedTabs = rememberVisitedTabs(navigation)
    val driveOpen = navigation.driveOpen
    // Something to remind of: reminders switched on and a team starred.
    val remindersWanted = remember(app, navigation) { remindersWanted(app.settings.tipOffReminders, app.favorites.teams, snapshotFlow { navigation.driveOpen }) }
    val tap = viewModel<OutsideTap>(factory = viewModelFactory { initializer { OutsideTap() } })
    ShellEffects(navigation, navigator, gate, app.car.name, app.bluetoothOutputs, remindersWanted, app.reminderStore, arrivals, tap, notices)
    // The player is a card the shell draws over the screens and under the bar; drive mode is a layer over both, and a
    // sheet is a window over all of it.
    val hasItem by app.core.collectPlaying { it.id != null }
    DropWhatCannotStay(app.core, navigator, hasItem = hasItem, driveOpen = driveOpen)
    val loaded by app.core.collectPlaying { it.id != null && it.status != NowPlaying.Status.Idle }
    val wanted = playerPlace(open = navigation.playerOpen && hasItem, loaded = loaded)
    val motion = rememberPlayerMotion(wanted)
    SideEffect { motion.follow(wanted, atOnce = driveOpen) }
    val drive = rememberDriveCover(driveOpen)
    val wide = wideWindow()
    // A tap on a tab while the player is open would change the screen it covers.
    val onTab: (NavKey) -> Unit = { if (!navigation.playerOpen) navigator.navigate(it) }
    val guard = remember(tap) { DoubleTapGuard(onPress = tap::movedOn) }
    val lastFocus = remember { LastFocus() }
    val uriHandler = LocalUriHandler.current
    val links = remember(uriHandler, notices) { NoticingUriHandler(uriHandler, notices) }
    // Read once here for every screen's washes, the sheets' too, and the mini player's colors.
    val schoolColors by remember(app) { schoolColorsOf(app.contentApi.schoolList) }.collectAsStateWithLifecycle(initialValue = emptyMap())

    Box(Modifier.fillMaxSize().ignoringSecondTaps(guard).background(Sideline.colors.field)) {
        // Every plain clickable under the shell, the sheets' too, whose windows take the locals with them.
        CompositionLocalProvider(LocalSchoolColors provides schoolColors, LocalIndication provides SquareIndication, LocalDoubleTapGuard provides guard, LocalListenerActed provides tap::movedOn, LocalUriHandler provides links) {
            // Kept composed and placed under drive mode, so that leaving it finds them as they were.
            UnderDrive(drive) {
                UnderPlayer(motion) {
                    CompositionLocalProvider(LocalBottomChrome provides bottomChrome(loaded, wide), LocalRail provides if (wide) RAIL_WIDTH else 0.dp, LocalLastFocus provides lastFocus) {
                        VisitedTabScreens(visitedTabs, navigation, navigator, decoratedByTab, sceneStrategies)
                    }
                    if (wide) TabRail(TABS, selected = navigation.topLevelRoute, onSelect = onTab)
                    ScreenNotice(navigation, notices)
                }
                PlayerCardOver(app, navigator, motion, wanted, miniPlace(wide), gate, navigation.playerEntry(decoratedByTab), lastFocus, underDrive = driveOpen, kept = { navigation.playerKept }, onTop = { navigation.current == PlayerRoute })
                if (!wide) TabBar(motion, TABS, selected = navigation.topLevelRoute, onSelect = onTab)
                // Over the open player, which covers the line above. A sheet of its own shows its own.
                if (navigation.current == PlayerRoute) NoticeLine(notices, noticePlace())
            }
            val backFromDrive: () -> Unit = {
                tap.movedOn()
                navigator.close(DriveRoute)
            }
            DriveLayer(drive, navigation.driveEntry(decoratedByTab), notices, onBack = backFromDrive)
            StatusAnnouncer(app.core)
        }
    }
}

/** The notice over the screens. A sheet's window would hide it, so the sheet on top shows it instead. */
@Composable
private fun BoxScope.ScreenNotice(navigation: NavigationState, notices: Notices) {
    val covered = navigation.playerOpen || navigation.driveOpen
    if (!covered && navigation.current !is Sheet) NoticeLine(notices, noticePlace())
}

/** Where the player's card is wanted: over the window while its route is [open], else the mini player while something is [loaded], else gone. */
private fun playerPlace(open: Boolean, loaded: Boolean): PlayerPlace = when {
    open -> PlayerPlace.Open
    loaded -> PlayerPlace.Mini
    else -> PlayerPlace.Gone
}

/** The player route's entry on the current tab, while the player is open. */
private fun NavigationState.playerEntry(decoratedByTab: Map<NavKey, List<NavEntry<NavKey>>>): NavEntry<NavKey>? {
    if (!playerOpen) return null
    return decoratedByTab.getValue(topLevelRoute).getOrNull(backStacks.getValue(topLevelRoute).indexOf(PlayerRoute))
}

/**
 * What a screen must keep clear at its bottom edge: the mini player, while something is [loaded], and the bar, which
 * float over the list, over the system inset. A [wide] window has no bar, and clear space around the mini player.
 */
@Composable
private fun bottomChrome(loaded: Boolean, wide: Boolean): Dp {
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val mini = when {
        !loaded -> 0.dp
        wide -> MINI_HEIGHT + MINI_CLEAR * 2
        else -> MINI_HEIGHT
    }
    return navigationBar + mini + if (wide) 0.dp else BAR_HEIGHT
}

/** Where the mini player stands: on the bar, or in a [wide] window beside the rail and clear of the bottom edge. */
private fun miniPlace(wide: Boolean): MiniPlace = if (wide) {
    MiniPlace(start = RAIL_WIDTH + MINI_CLEAR, end = MINI_CLEAR, under = MINI_CLEAR)
} else {
    MiniPlace(start = MINI_INSET, end = MINI_INSET, under = BAR_HEIGHT)
}

/**
 * The screens and what belongs to them, under the player's card. Under an open player at rest they are not drawn, read out
 * or focused. They stay placed, so that the first frame of a close does not record them anew.
 */
@Composable
private fun UnderPlayer(motion: PlayerMotion, content: @Composable BoxScope.() -> Unit) {
    val covered = motion.covering
    Box(
        Modifier
            .fillMaxSize()
            .drawWithContent { if (!motion.covering) drawContent() }
            // While the card moves over them they are drawn into a layer of their own once, and it each frame.
            .graphicsLayer { compositingStrategy = if (motion.moving) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
            .then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)
            .focusProperties { onEnter = { if (motion.covering) cancelFocusChange() } }
            .focusGroup(),
        content = content,
    )
}

/** The player's card over the screens: [PlayerSurface] with its page. */
@Composable
private fun PlayerCardOver(
    app: AppGraph,
    navigator: Navigator,
    motion: PlayerMotion,
    wanted: PlayerPlace,
    mini: MiniPlace,
    gate: FirstFrameGate,
    entry: NavEntry<NavKey>?,
    lastFocus: LastFocus,
    underDrive: Boolean,
    kept: () -> Boolean,
    onTop: () -> Boolean,
) {
    PlayerSurface(
        core = app.core,
        clock = app.clock,
        connection = app.player,
        navigator = navigator,
        motion = motion,
        wanted = wanted,
        gate = gate,
        entry = entry,
        lastFocus = lastFocus,
        place = mini,
        underDrive = underDrive,
        kept = kept,
    ) { player, page, scroll, handles ->
        PlayerPage(app, navigator, player, page, shown = { motion.pageShown && !underDrive }, onTop, scroll, handles)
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
    val pages = rememberTabPages(stack, decorated, active)
    val tabLifecycle = rememberTabLifecycleOwner(if (active && !navigation.driveOpen) Lifecycle.State.RESUMED else Lifecycle.State.CREATED)
    val sceneState = rememberSceneState(
        entries = pages.entries,
        sceneStrategies = sceneStrategies,
        onBack = navigator::goBack,
    )
    val navigationEventState = rememberNavigationEventState(sceneState)
    // The open player and drive mode take back themselves, and a sheet in its window.
    val covered = navigation.playerOpen || navigation.driveOpen
    if (active && !covered) {
        // Back to the player previews nothing: the page it would show under is not where Back goes.
        if (navigation.pageFromPlayer) {
            BackHandler(onBack = navigator::goBack)
        } else {
            NavigationBackHandler(sceneState, navigationEventState, onBackCompleted = navigator::goBack)
        }
        // Back from a non-start tab at its root lands on the start tab before leaving the app.
        BackHandler(enabled = route != navigation.startRoute && pages.entries.size == 1, onBack = navigator::goBack)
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
                transitionSpec = { navigation.pushMotion(pages.cameWithTab(targetState)) },
                popTransitionSpec = { navigation.popMotion(pages.cameWithTab(targetState)) },
                predictivePopTransitionSpec = { PAGE_PREVIEW },
            )
        }
    }
}
