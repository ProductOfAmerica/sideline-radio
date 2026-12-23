package app.sideline.radio.ui.components

import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

/**
 * Where a sheet's content, or the player's page, puts a reader of its subject's wash, which what holds it draws from its
 * top. Read as that draws, so a wash that animates draws each frame without composing anew.
 */
internal val LocalSheetWash = staticCompositionLocalOf<MutableState<(() -> Wash)?>?> { null }

private val WINDOW = DialogProperties(
    dismissOnClickOutside = false,
    usePlatformDefaultWidth = false,
    decorFitsSystemWindows = false,
    // The sheet draws its own, which follows it as it is dragged.
    scrimAlpha = 0f,
)

/** The flags of a window that is only drawn. */
private const val PASSING = FLAG_NOT_TOUCHABLE or FLAG_NOT_FOCUSABLE

private val SHAPE = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

/** What shows at least of the screen under a sheet, below the status bar. */
private val TOP_GAP = 12.dp

/** The widest a sheet is in a wide window. */
private val SHEET_WIDEST = 640.dp

/** kit.js's game sheets: wash(a, b, 340), shorter than a screen's, so it has faded into the sheet above its last rows. */
private val SHEET_WASH_HEIGHT = 340.dp

private const val BACK_SHARE = 0.25f

// A sheet over the screen it opened on (kit.css's .sheet, .scrim and .handle), as tall as its content: a handle, rounded
// top corners, and a dark scrim that follows the sheet as it is dragged. It is a window of its own, so it covers the tab
// bar, the player and the notice line. ui/nav/SheetSceneStrategy.kt shows routes in one.

/** Where a sheet is. Its offset is how far below its place it is drawn. */
internal enum class SheetPlace { Down, Up }

/** A sheet's place on screen. Made by [rememberSheetState] where the sheet is shown, so that what removes the sheet can [hide] it first. */
@Stable
class SheetState internal constructor(up: Boolean) {
    internal val place = AnchoredDraggableState(if (up) SheetPlace.Up else SheetPlace.Down)

    /** How far a back gesture has gone, 0 to 1. The sheet follows it down by up to [BACK_SHARE] of its height. */
    internal val back = Animatable(0f)

    /**
     * Whether the sheet is on its way off the screen: from [hide] until it is gone, or until its removal is called off,
     * as when its route is opened again while it slides away.
     */
    internal var leaving by mutableStateOf(false)
        private set

    /** Whether the sheet, let go, is settling down by itself ([LandingFling]). */
    internal var landing by mutableStateOf(false)

    /** Slides the sheet off the screen. Cancelled, the sheet is no longer [leaving] and comes back up. */
    suspend fun hide() {
        leaving = true
        try {
            // One let go on its way down lands by itself: taking over would start its slide again from rest.
            snapshotFlow { landing }.first { !it }
            slide(SheetPlace.Down)
        } catch (cancellation: CancellationException) {
            leaving = false
            throw cancellation
        }
    }

    /**
     * A touch does not stop it. One that caught the slide away would end NavDisplay's removal of the
     * scene with the window still up, and one that caught the slide up could leave the sheet down with
     * its route still on top. A touch starts a drag at once while the sheet moves.
     */
    internal suspend fun slide(to: SheetPlace) {
        // Never measured: a sheet kept from composing under drive mode has nowhere to slide from.
        if (place.anchors.size == 0) return
        // A sheet dragged down is there already, and a slide of no distance would still hold its window up for its time.
        if (place.offset == place.anchors.positionOf(to)) return
        place.anchoredDrag(to, MutatePriority.PreventUserInput) { anchors, target ->
            animate(initialValue = place.requireOffset(), targetValue = anchors.positionOf(target), animationSpec = SLIDE) { value, velocity -> dragTo(newOffset = value, lastKnownVelocity = velocity) }
        }
    }

    /** How far below its place the sheet is drawn, in pixels; NaN until it has been measured. */
    internal fun drawnOffset(): Float = place.offset + back.value * place.anchors.positionOf(SheetPlace.Down) * BACK_SHARE

    /** How much of the sheet shows, 0 to 1, which the scrim follows. */
    internal fun shown(): Float {
        val down = place.anchors.positionOf(SheetPlace.Down)
        return if (down.isNaN() || down == 0f) 0f else (1f - drawnOffset() / down).coerceIn(0f, 1f)
    }
}

/** Up at once when the activity is made again with the sheet showing, as after a rotation; else it slides up. */
@Composable
fun rememberSheetState(): SheetState {
    var shown by rememberSaveable { mutableStateOf(false) }
    val state = remember { SheetState(up = shown) }
    // Again once a removal is called off, which would else leave the sheet where its slide away stopped.
    LaunchedEffect(state, state.leaving) {
        if (state.leaving) return@LaunchedEffect
        // Its place is known once it has been measured: sliding sooner would put it up at once.
        snapshotFlow { state.place.anchors.size }.first { it > 0 }
        state.slide(SheetPlace.Up)
        shown = true
    }
    return state
}

/**
 * [content] on a sheet in a window of its own. [onClose] is asked for when the listener taps the
 * scrim, goes back or drags the sheet down; whoever removes the sheet then calls [SheetState.hide].
 * [onTop] says this sheet is the one on top, which shows the app's [notices] over itself: the shell's
 * notice is behind the sheet's window. Inside, [LocalBottomChrome] is the system bar, and the content
 * hands up its wash through [LocalSheetWash].
 */
@Composable
fun Sheet(state: SheetState, onTop: Boolean, notices: Notices, onClose: () -> Unit, content: @Composable () -> Unit) {
    val close by rememberUpdatedState(onClose)
    Dialog(onDismissRequest = { close() }, properties = WINDOW) {
        SheetWindow(touchable = !state.leaving)
        SheetClosing(state, close = { close() })
        Box(Modifier.fillMaxSize().ignoringSecondTaps(LocalDoubleTapGuard.current)) {
            Scrim(state, onClose = { close() })
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(top = TOP_GAP)) { SheetPanel(state, onTop, content) }
            if (onTop) NoticeLine(notices, noticePlace())
        }
    }
}

/** The bar at the top of a sheet and of the player, kit.css's .handle, [top] below the top. */
@Composable
internal fun Handle(top: Dp) {
    Box(Modifier.fillMaxWidth().padding(top = top), contentAlignment = Alignment.Center) {
        Box(Modifier.size(width = 36.dp, height = 4.dp).background(Sideline.colors.handle, CircleShape))
    }
}

/**
 * Asks to [close] once the sheet is dragged and let go on its way down, or a back gesture completes. A cancelled one
 * slides it back.
 */
@Composable
private fun SheetClosing(state: SheetState, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val acted = LocalListenerActed.current
    // As it starts to land, so the screen under it need not wait for it to arrive; or let go where it is already down.
    LaunchedEffect(state) {
        snapshotFlow { state.landing || state.place.settledValue == SheetPlace.Down }.dropWhile { it }.filter { it }.collect { close() }
    }
    PredictiveBackHandler { progress ->
        try {
            progress.collect { event -> state.back.snapTo(event.progress) }
            acted()
            close()
        } catch (cancellation: CancellationException) {
            scope.launch { state.back.animateTo(0f, BACK_RETURN) }
            throw cancellation
        }
    }
}

/** The sheet itself, at the bottom of the window: dragged while it is on top, [content] under its handle. */
@Composable
private fun BoxScope.SheetPanel(state: SheetState, onTop: Boolean, content: @Composable () -> Unit) {
    val settle = AnchoredDraggableDefaults.flingBehavior(state.place, animationSpec = SLIDE)
    val fling = remember(state, settle) { LandingFling(settle, state) }
    val connection = remember(state, fling) { SheetScroll(state.place, fling) }
    val fill = Sideline.colors.sheet
    val handedUp = remember { mutableStateOf<(() -> Wash)?>(null) }
    // Remembered as the compiler remembers a lambda written inline: a new one each composition would redraw the sheet.
    val washed = remember(handedUp, fill) { Modifier.wash(height = SHEET_WASH_HEIGHT, ground = fill) { handedUp.value?.invoke() ?: Wash.None } }
    // In a wide window the sheet stands in the middle, clear of the system's bars at the sides.
    val width = if (wideWindow()) Modifier.windowInsetsPadding(sideInsets).widthIn(max = SHEET_WIDEST) else Modifier
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .then(width)
            .fillMaxWidth()
            .sheetPlace(state)
            // A sheet on its way out takes no drags.
            .then(if (onTop) Modifier.nestedScroll(connection) else Modifier)
            .anchoredDraggable(state.place, Orientation.Vertical, enabled = onTop, flingBehavior = fling)
            .clip(SHAPE)
            .background(fill, SHAPE)
            .then(washed)
            .windowInsetsPadding(sideInsets),
    ) {
        Handle(top = 8.dp)
        val bottomChrome = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        CompositionLocalProvider(LocalBottomChrome provides bottomChrome, LocalRail provides 0.dp, LocalSheetWash provides handedUp, LocalLastFocus provides null) { content() }
    }
}

/**
 * The dialog window's own settings that [DialogProperties] does not reach. A window that is not [touchable] is only
 * drawn: touches and Back reach the screen under it.
 */
@Composable
private fun SheetWindow(touchable: Boolean) {
    val window = checkNotNull(LocalWindow.current) { "A dialog has a window" }
    val view = LocalView.current
    SideEffect {
        // The sheet slides by itself; the platform's dialog animation would also scale the whole window.
        window.setWindowAnimations(android.R.style.Animation)
        // Light icons, as the activity has them: the scrim and the sheet are dark.
        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }
    // The window covers the screen, so the screen under a sheet sliding away would else take no touch, nor Back, until it
    // is gone.
    SideEffect { if (touchable) window.clearFlags(PASSING) else window.addFlags(PASSING) }
}

/** Darkens the screen under the sheet as the sheet comes up. A tap on it closes the sheet. */
@Composable
private fun Scrim(state: SheetState, onClose: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(Sideline.colors.scrim, alpha = state.shown()) }
            .pointerInput(Unit) { detectTapGestures { onClose() } }
            // After the sheet's own content, as the last thing to reach.
            .semantics {
                contentDescription = "Close"
                traversalIndex = 1f
                onClick {
                    onClose()
                    true
                }
            },
    )
}

/** Sets the sheet's places from its measured height and draws it at its offset. */
private fun Modifier.sheetPlace(state: SheetState) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val down = placeable.height.toFloat()
    if (state.place.anchors.positionOf(SheetPlace.Down) != down) {
        state.place.updateAnchors(
            DraggableAnchors {
                SheetPlace.Down at down
                SheetPlace.Up at 0f
            },
            state.place.targetValue,
        )
    }
    layout(width = placeable.width, height = placeable.height) {
        placeable.place(x = 0, y = state.drawnOffset().roundToInt())
    }
}

/**
 * A drag that the content scrolls with moves the sheet first while the sheet is out of its place, and
 * what the content leaves over at its top drags the sheet down. As Material's sheet does, in
 * androidx compose/material3 SheetDefaults.kt (ConsumeSwipeWithinBottomSheetBoundsNestedScrollConnection).
 */
private class SheetScroll(private val place: AnchoredDraggableState<SheetPlace>, private val fling: FlingBehavior) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset = if (available.y < 0f && source == NestedScrollSource.UserInput) Offset(0f, place.dispatchRawDelta(available.y)) else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = if (source == NestedScrollSource.UserInput && available.y != 0f) Offset(0f, place.dispatchRawDelta(available.y)) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity = // Let go below its place while moving up: the sheet settles, and the content does not fling.
        if (available.y < 0f && place.requireOffset() > place.anchors.minPosition()) {
            place.fling(fling, available.y)
            available
        } else {
            Velocity.Zero
        }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        // Resting in its place there is nothing to settle, and a flick that runs the content to its top does not move it.
        if (place.offset == place.anchors.positionOf(place.currentValue)) return Velocity.Zero
        place.fling(fling, available.y)
        return available
    }
}
