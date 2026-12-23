package app.sideline.radio.ui.player

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalViewConfiguration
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
import app.sideline.radio.ui.components.LastFocus
import app.sideline.radio.ui.components.LocalListenerActed
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.sideInsets
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlin.coroutines.cancellation.CancellationException

/** Frames from the card first showing to the page being composed ahead, unplaced. */
private const val WARM_FRAMES = 2

/** A card let go this fast, a second, is flicked: the speed that decides where a sheet goes. */
private val MIN_FLING = 125.dp

/**
 * Where the mini player stands at rest, inside the system's insets: [start] in from the window's start side, [end] from
 * its end side and [under] up from its bottom.
 */
internal data class MiniPlace(val start: Dp, val end: Dp, val under: Dp)

/**
 * The player as one card in the window, between the mini player and the whole screen ([motion]): the mini player is its
 * one end, the page its other, and between them the card grows from the one to the other. The shell draws it over the
 * screens and under the tab bar, the mini player standing at [place]. [underDrive] says drive mode is over all of it, and [kept], read as it changes, that the
 * player is still on a stack. [page] draws the player page; [entry] is the
 * player route's while it is on a stack, whose content keeps the page's model; [lastFocus] is what of the screens under it last had focus.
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
    lastFocus: LastFocus,
    place: MiniPlace,
    underDrive: Boolean,
    kept: () -> Boolean,
    page: @Composable (player: NowPlaying, page: PlayerPageState, scroll: ScrollState, handles: PageHandles) -> Unit,
) {
    val session = remember { PlayerSession().apply { pick = core.state.value.loadedPick(null) } }
    val card = rememberCardState(core, session)
    val scroll = rememberScrollState()
    val shownPage = rememberRecord(session.model, motion, scroll, kept).orPicked(card.player.id, card.pickedPage, namedTeams(session.pick, card.player))
    val composed = rememberComposed(wanted, motion, gate)

    val open = wanted == PlayerPlace.Open
    val close: () -> Unit = { navigator.close(PlayerRoute) }
    val acted = LocalListenerActed.current
    PlayerBack(motion, enabled = open && !underDrive) {
        acted()
        close()
    }
    val miniFocus = remember { MiniFocus() }
    val chevron = remember { FocusRequester() }
    FocusWithCard(open, motion, miniFocus, chevron, lastFocus)
    val flight = remember(motion) { PlayerFlight(motion) }
    val handles = remember(flight, chevron) { PageHandles(art = { slot, url -> flight.place(ArtEnd.Hero, slot, url) }, close = Modifier.focusRequester(chevron)) }
    val wash = remember { mutableStateOf<(() -> Wash)?>(null) }

    val minFling = with(LocalDensity.current) { MIN_FLING.toPx() }
    val slop = LocalViewConfiguration.current.touchSlop
    val letGo = { velocity: Float -> letGo(motion, navigator, velocity, minFling, slop) }
    val mini = rememberMiniLook(session, card.player)

    SurfaceBox(motion, place) {
        if (composed.card) {
            CompositionLocalProvider(LocalPlayerSession provides session) {
                entry?.Content()
                Scrim(motion, open)
                Box(Modifier.fillMaxSize().passingWhile { motion.leaving }.graphicsLayer { translationY = motion.away * (size.height - motion.miniTop) }) {
                    MiniShadow(motion, place)
                    PlayerCard(motion, letGo) {
                        CardGround(motion, mini.colors, wash)
                        PageEnd(motion, flight, open, close, wash) {
                            if (composed.page) page(card.player, shownPage, scroll, handles)
                        }
                        MiniEnd(motion, flight, mini, place, clock, connection, navigator, miniFocus.modifier)
                    }
                    if (composed.page) Flyers(flight, motion, heroArt(card.player, shownPage.shownFor(card.player.id)))
                }
            }
        }
    }
}

/** The surface's root, the whole window, which computes [motion]'s way from where the mini player stands, [place]. */
@Composable
private fun SurfaceBox(motion: PlayerMotion, place: MiniPlace, content: @Composable () -> Unit) {
    val navigationBar = WindowInsets.navigationBars
    val sides = sideInsets
    Box(
        Modifier
            .fillMaxSize()
            // Computed, never measured from the bar, which moves.
            .layout { measurable, constraints ->
                motion.miniTop = (constraints.maxHeight - place.under.roundToPx() - navigationBar.getBottom(this) - miniHeight().roundToPx()).toFloat()
                motion.miniLeft = (sides.getLeft(this, layoutDirection) + place.start.roundToPx()).toFloat()
                motion.miniRight = (sides.getRight(this, layoutDirection) + place.end.roundToPx()).toFloat()
                val placeable = measurable.measure(constraints)
                layout(width = placeable.width, height = placeable.height) { placeable.place(x = 0, y = 0) }
            },
    ) { content() }
}

/** What the card draws of the core's state, read together so that none of it lags the rest: what plays, and the page its pick knows. */
private data class CardState(val player: NowPlaying, val pickedPage: PlayerPageState.Loaded?)

/** What the surface composes: its [card] at all, and the [page] with it. */
private data class Composed(val card: Boolean, val page: Boolean)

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
 * hidden by a card that no finger holds and the player is not [kept] under what hides it.
 */
@Composable
private fun rememberRecord(model: PlayerViewModel?, motion: PlayerMotion, scroll: ScrollState, kept: () -> Boolean): PlayerPageState {
    var record by remember { mutableStateOf<PlayerPageState>(PlayerPageState.Loading) }
    LaunchedEffect(model) {
        model?.state?.collect { state ->
            snapshotFlow { motion.moving }.first { moving -> !moving }
            if (state != PlayerPageState.Loading) record = state
        }
    }
    val isKept by rememberUpdatedState(kept)
    LaunchedEffect(motion) {
        snapshotFlow { !motion.pageShown && !motion.held && !isKept() }.drop(1).filter { it }.collect {
            record = PlayerPageState.Loading
            scroll.scrollTo(0)
        }
    }
    return record
}

/**
 * The card while there is one on screen, and its page once composed ahead ([rememberWarm]), or as soon as it is opened or
 * moved.
 */
@Composable
private fun rememberComposed(wanted: PlayerPlace, motion: PlayerMotion, gate: FirstFrameGate): Composed {
    val card = wanted != PlayerPlace.Gone || motion.onScreen
    val warm = rememberWarm(card, gate)
    return Composed(card = card, page = card && (warm || wanted == PlayerPlace.Open || motion.moving))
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
 * Focus goes with the card: into the page, its [chevron] first, as it opens, and back to where it was, [mini] or the
 * screens' [last] focused, as it closes with a keyboard in use.
 */
@Composable
private fun FocusWithCard(open: Boolean, motion: PlayerMotion, mini: MiniFocus, chevron: FocusRequester, last: LastFocus) {
    val focus = LocalFocusManager.current
    val input = LocalInputModeManager.current
    // Whether the mini player had focus as the player opened; null while it has not opened.
    var fromMini by remember { mutableStateOf<Boolean?>(null) }
    var fromScreens by remember { mutableStateOf<FocusRequester?>(null) }
    LaunchedEffect(open) {
        if (open) {
            fromMini = mini.focused
            // Read before focus is cleared, which with a keyboard in use puts it on a screen's first item for a moment.
            fromScreens = last.requester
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
            if (wasMini) mini.requester.requestFocus() else fromScreens?.requestFocus()
        }
    }
}
