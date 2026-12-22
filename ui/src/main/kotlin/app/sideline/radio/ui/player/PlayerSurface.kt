package app.sideline.radio.ui.player

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.nowPlaying
import app.sideline.radio.playback.PlayerConnection
import app.sideline.radio.ui.FirstFrameGate
import app.sideline.radio.ui.components.Handle
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalSchoolColors
import app.sideline.radio.ui.components.LocalSheetWash
import app.sideline.radio.ui.components.PlacedWhile
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlin.coroutines.cancellation.CancellationException

/** Frames from the card first showing to the page being composed ahead, unplaced. */
private const val WARM_FRAMES = 2

/** A card let go this fast, a second, is flicked: the speed that decides where a sheet goes. */
private val MIN_FLING = 125.dp

/**
 * The player as one card in the window, between the mini player and the whole screen ([motion]): the mini player is its
 * one end, the page its other, and between them the card grows from the one to the other. The shell draws it over the
 * screens and under the tab bar, [barHeight] tall above the system's. [page] draws the player page; [entry] is the
 * player route's while it is on a stack, whose content keeps the page's model; [underFocus] holds the screens under it.
 */
@Composable
internal fun PlayerSurface(
    core: Core,
    clock: Clock,
    connection: PlayerConnection,
    navigator: Navigator,
    motion: PlayerMotion,
    wanted: PlayerPlace,
    gate: FirstFrameGate,
    entry: NavEntry<NavKey>?,
    underFocus: FocusRequester,
    barHeight: Dp,
    page: @Composable (player: NowPlaying, page: PlayerPageState, scroll: ScrollState, handles: PageHandles) -> Unit,
) {
    val session = remember { PlayerSession().apply { pick = core.state.value.loadedPick(null) } }
    val card = rememberCardState(core, session)
    val scroll = rememberScrollState()
    val shownPage = rememberRecord(session.model, motion, scroll).orPicked(card.player.id, card.pickedPage, namedTeams(session.pick, card.player))
    val present = wanted != PlayerPlace.Gone || motion.onScreen
    val warm = rememberWarm(present, gate)
    val composePage = present && (warm || wanted == PlayerPlace.Open || motion.moving)

    val open = wanted == PlayerPlace.Open
    val close = { navigator.close(PlayerRoute) }
    PlayerBack(motion, enabled = open, close)
    val miniFocus = remember { MiniFocus() }
    val chevron = remember { FocusRequester() }
    FocusWithCard(open, motion, miniFocus, chevron, underFocus)
    val handles = remember(chevron) { PageHandles(close = Modifier.focusRequester(chevron)) }
    val wash = remember { mutableStateOf<(() -> Wash)?>(null) }

    val minFling = with(LocalDensity.current) { MIN_FLING.toPx() }
    val slop = LocalViewConfiguration.current.touchSlop
    val letGo = { velocity: Float -> letGo(motion, navigator, velocity, minFling, slop) }

    val navigationBar = WindowInsets.navigationBars
    Box(
        Modifier
            .fillMaxSize()
            // Computed, never measured from the bar, which moves.
            .layout { measurable, constraints ->
                motion.miniTop = (constraints.maxHeight - barHeight.roundToPx() - navigationBar.getBottom(this) - MINI_HEIGHT.roundToPx()).toFloat()
                val placeable = measurable.measure(constraints)
                layout(width = placeable.width, height = placeable.height) { placeable.place(x = 0, y = 0) }
            },
    ) {
        if (present) {
            CompositionLocalProvider(LocalPlayerSession provides session) {
                entry?.Content()
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = motion.away * (size.height - motion.miniTop) }) {
                    val field = Sideline.colors.field
                    PlayerCard(motion, minFling, letGo, ground = Modifier.drawBehind { drawRect(field) }) {
                        PageEnd(motion, open, close, wash) {
                            if (composePage) page(card.player, shownPage, scroll, handles)
                        }
                        MiniEnd(clock, connection, navigator, motion, session, card.player, miniFocus.modifier)
                    }
                }
            }
        }
    }
}

/** What the card draws of the core's state, read together so that none of it lags the rest: what plays, and the page its pick knows. */
private data class CardState(val player: NowPlaying, val pickedPage: PlayerPageState.Loaded?)

/** Whether the mini player has focus, for the card to come back to it. */
private class MiniFocus {
    val requester = FocusRequester()
    var focused = false
    val modifier: Modifier = Modifier.focusRequester(requester).onFocusChanged { focused = it.hasFocus }
}

/**
 * The core's state as the card draws it, while the caller's lifecycle is started, and the pick of what is loaded kept in
 * [session] ([loadedPick]). Once unloaded it stays as it was, for the card that is leaving.
 */
@Composable
private fun rememberCardState(core: Core, session: PlayerSession): CardState {
    var card by remember { mutableStateOf(CardState(nowPlaying(core.state.value), core.state.value.pickedPage(session.pick))) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(core, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            core.state.collect { state ->
                session.pick = state.loadedPick(session.pick)
                val player = nowPlaying(state)
                if (player.id != null) card = CardState(player, state.pickedPage(session.pick))
            }
        }
    }
    return card
}

/**
 * The page's record, as the player's [model] fetched it: taken only while the card rests, so that nothing composes anew
 * mid-move; kept through a reopen until the next; forgotten, and the page [scroll]ed back to its top, once the page is
 * hidden.
 */
@Composable
private fun rememberRecord(model: PlayerViewModel?, motion: PlayerMotion, scroll: ScrollState): PlayerPageState {
    var record by remember { mutableStateOf<PlayerPageState>(PlayerPageState.Loading) }
    LaunchedEffect(model) {
        model?.state?.collect { state ->
            snapshotFlow { motion.moving }.first { moving -> !moving }
            if (state != PlayerPageState.Loading) record = state
        }
    }
    LaunchedEffect(motion) {
        snapshotFlow { motion.pageShown }.drop(1).filter { !it }.collect {
            record = PlayerPageState.Loading
            scroll.scrollTo(0)
        }
    }
    return record
}

/**
 * True [WARM_FRAMES] frames after the card first shows anything, and never in the launch screen's frame: the page is
 * composed ahead then, so that a first drag only places and draws it.
 */
@Composable
private fun rememberWarm(present: Boolean, gate: FirstFrameGate): Boolean {
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(present) {
        warm = false
        if (!present) return@LaunchedEffect
        gate.shown()
        repeat(WARM_FRAMES) { withFrameNanos {} }
        warm = true
    }
    return warm
}

/** Back closes the open player, the card following the gesture down first. */
@Composable
private fun PlayerBack(motion: PlayerMotion, enabled: Boolean, close: () -> Unit) {
    PredictiveBackHandler(enabled) { events ->
        try {
            events.collect { event -> motion.back(event.progress) }
            close()
        } catch (cancellation: CancellationException) {
            motion.cancelBack()
            throw cancellation
        }
    }
}

/**
 * Focus goes with the card: into the page, its [chevron] first, as it opens, and back to where it was, [mini] or a screen
 * [under] it, as it closes with a keyboard in use.
 */
@Composable
private fun FocusWithCard(open: Boolean, motion: PlayerMotion, mini: MiniFocus, chevron: FocusRequester, under: FocusRequester) {
    val focus = LocalFocusManager.current
    val input = LocalInputModeManager.current
    // Whether the mini player had focus as the player opened; null while it has not opened.
    var fromMini by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(open) {
        if (open) {
            fromMini = mini.focused
            if (!mini.focused) under.saveFocusedChild()
            // A field under the player loses focus, and its keyboard goes with it.
            focus.clearFocus()
            snapshotFlow { motion.pageShown }.first { it }
            withFrameNanos {}
            chevron.requestFocus()
        } else {
            val wasMini = fromMini ?: return@LaunchedEffect
            fromMini = null
            // In touch mode, focus back on a text field would bring the keyboard up.
            if (input.inputMode != InputMode.Keyboard) return@LaunchedEffect
            snapshotFlow { motion.covering }.first { !it }
            withFrameNanos {}
            if (wasMini) mini.requester.requestFocus() else under.restoreFocusedChild()
        }
    }
}

/** The finger lets go: the card settles ([PlayerMotion.release]) and the route follows where it goes. */
private fun letGo(motion: PlayerMotion, navigator: Navigator, velocity: Float, minFling: Float, slop: Float) {
    when (motion.release(velocity, minFling, slop)) {
        PlayerPlace.Open -> navigator.navigate(PlayerRoute)
        PlayerPlace.Mini -> navigator.close(PlayerRoute)
        PlayerPlace.Gone, null -> Unit
    }
}

/**
 * The card: the whole window, clipped to where it is between its ends, drawn on [ground], dragged and caught by the
 * finger, with the page's scroll handed on to it ([PlayerScroll]). [letGo] settles it.
 */
@Composable
private fun PlayerCard(motion: PlayerMotion, minFling: Float, letGo: (velocity: Float) -> Unit, ground: Modifier, content: @Composable () -> Unit) {
    val settle by rememberUpdatedState(letGo)
    val scrolls = remember(motion, minFling) { PlayerScroll(motion, minFling) { velocity -> settle(velocity) } }
    val drags = rememberDraggableState { motion.drag(it) }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                clip = true
                shape = CardShape(cardAt(motion, size), MINI_CORNER.toPx() * (1 - motion.progress))
            }
            .nestedScroll(scrolls)
            .draggable(
                state = drags,
                orientation = Orientation.Vertical,
                enabled = !motion.leaving,
                // Catching a moving card presses nothing on it.
                startDragImmediately = motion.moving,
                onDragStarted = { motion.grab() },
                onDragStopped = { velocity -> settle(velocity) },
            )
            .then(ground),
    ) { content() }
}

/** The card's bounds in a surface of [size] where [motion] has it ([cardBounds]). */
private fun Density.cardAt(motion: PlayerMotion, size: Size): Rect {
    val mini = MINI_HEIGHT.roundToPx().toFloat()
    return cardBounds(progress = motion.progress, window = size, bar = size.height - motion.miniTop - mini, mini = mini, inset = MINI_INSET.roundToPx().toFloat())
}

/**
 * The card's upper end: the page under its handle, below the status bar, coming in as the card nears the window. It is a
 * pane of its own, which a screen reader can dismiss while the player is [open].
 */
@Composable
private fun PageEnd(motion: PlayerMotion, open: Boolean, close: () -> Unit, wash: MutableState<(() -> Wash)?>, content: @Composable () -> Unit) {
    PlacedWhile({ motion.pageShown }) {
        val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Column(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = (1 - motion.progress) * motion.miniTop
                    alpha = pageAlpha(motion.progress)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .semantics {
                    isTraversalGroup = true
                    if (open) {
                        paneTitle = "Player"
                        dismiss {
                            close()
                            true
                        }
                    }
                },
        ) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Handle(top = 0.dp)
            CompositionLocalProvider(LocalBottomChrome provides navigationBar, LocalSheetWash provides wash) {
                Box(Modifier.weight(1f)) { content() }
            }
        }
    }
}

/** The card's lower end: the mini player, riding the card's top up as its parts fade, placed only short of open. */
@Composable
private fun MiniEnd(
    clock: Clock,
    connection: PlayerConnection,
    navigator: Navigator,
    motion: PlayerMotion,
    session: PlayerSession,
    player: NowPlaying,
    focus: Modifier,
) {
    val schoolColors = LocalSchoolColors.current
    val game = session.pick?.takeIf { it.covers(player.id) }?.miniGame(schoolColors)
    val palette = miniPlayerPalette(home = game?.homeColor ?: player.item?.color, away = game?.awayColor)
    val colors = rememberMiniColors(palette)
    PlacedWhile({ motion.miniShown }) {
        MiniPlayerRow(
            player = player,
            game = game,
            palette = palette,
            colors = colors,
            clock = clock,
            onOpen = { navigator.navigate(PlayerRoute) },
            onMainAction = { connection.perform(player) },
            modifier = Modifier
                .padding(horizontal = MINI_INSET)
                .graphicsLayer {
                    translationY = (1 - motion.progress) * motion.miniTop
                    alpha = miniAlpha(motion.progress)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .then(focus),
        )
    }
}
