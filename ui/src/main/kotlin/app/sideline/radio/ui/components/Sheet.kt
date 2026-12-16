package app.sideline.radio.ui.components

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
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
import androidx.compose.ui.graphics.Color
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

/** Where the content of a [SheetHeight.Full] sheet (such as the Spotify-style player) puts a reader of the colour for its top gradient. */
internal val LocalSheetWash = staticCompositionLocalOf<MutableState<(() -> Color)?>?> { null }

/** Where a sheet's content says how far above the system bar the notice line goes, to keep clear of what it pins there (the game sheet's Listen). */
internal val LocalSheetNoticeLift = staticCompositionLocalOf<MutableState<Dp>?> { null }

private val WINDOW = DialogProperties(
    dismissOnClickOutside = false,
    usePlatformDefaultWidth = false,
    decorFitsSystemWindows = false,
    // The sheet draws its own, which follows it as it is dragged.
    scrimAlpha = 0f,
)

private val SHAPE = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

/** What shows of the screen under a full sheet, below the status bar. */
private val TOP_GAP = 12.dp

private const val BACK_SHARE = 0.25f

private val SLIDE = tween<Float>(durationMillis = 280)

// A sheet over the screen it opened on (spec frames 9 and 12): a handle, rounded top corners, and a
// dark scrim that follows the sheet as it is dragged. It is a window of its own, so it covers the
// tab bar, the mini player and the notice line. ui/nav/SheetScene.kt shows routes in one.

/** How tall a sheet is. */
enum class SheetHeight {
    /** All of the screen below the status bar, whatever its content: its content can keep a part pinned to the bottom. */
    Full,

    /** As tall as its content, up to [Full]'s height. */
    Partial,
}

/** Where a sheet is. Its offset is how far below its place it is drawn. */
internal enum class SheetPlace { Down, Up }

/** A sheet's place on screen. Made by [rememberSheetState] where the sheet is shown, so that what removes the sheet can [hide] it first. */
@Stable
class SheetState internal constructor(up: Boolean) {
    internal val place = AnchoredDraggableState(if (up) SheetPlace.Up else SheetPlace.Down)

    /** How far a back gesture has gone, 0 to 1. The sheet follows it down by up to [BACK_SHARE] of its height. */
    internal val back = Animatable(0f)

    /** Slides the sheet off the screen. */
    suspend fun hide() {
        slide(SheetPlace.Down)
    }

    /**
     * A touch does not stop it. One that caught the slide away would end NavDisplay's removal of the
     * scene with the window still up, and one that caught the slide up could leave the sheet down with
     * its route still on top. A touch starts a drag at once while the sheet moves.
     */
    internal suspend fun slide(to: SheetPlace) {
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
    LaunchedEffect(state) {
        // Its place is known once it has been measured: sliding sooner would put it up at once.
        snapshotFlow { state.place.anchors.size }.first { it > 0 }
        state.slide(SheetPlace.Up)
        shown = true
    }
    return state
}

/**
 * [content] on a sheet of [height] in a window of its own. [onClose] is asked for when the listener
 * taps the scrim, goes back or drags the sheet down; whoever removes the sheet then calls
 * [SheetState.hide]. [onTop] says this sheet is the one on top, which shows the app's [notices]: the
 * shell's notice line is behind the sheet's window. Inside, [LocalBottomChrome] is the system bar.
 */
@Composable
fun Sheet(state: SheetState, height: SheetHeight, onTop: Boolean, notices: Notices, onClose: () -> Unit, content: @Composable () -> Unit) {
    val close by rememberUpdatedState(onClose)
    val noticeLift = remember { mutableStateOf(0.dp) }
    Dialog(onDismissRequest = { close() }, properties = WINDOW) {
        SheetWindow()
        SheetClosing(state, close = { close() })
        Box(Modifier.fillMaxSize()) {
            Scrim(state, onClose = { close() })
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(top = TOP_GAP)) {
                CompositionLocalProvider(LocalSheetNoticeLift provides noticeLift) { SheetPanel(state, height, onTop, content) }
            }
            if (onTop) {
                val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                NoticeLine(notices, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = bottom + 8.dp + noticeLift.value))
            }
        }
    }
}

/** Asks to [close] once the sheet is dragged down and let go there, or a back gesture completes. A cancelled one slides it back. */
@Composable
private fun SheetClosing(state: SheetState, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    // Dragged down and let go there.
    LaunchedEffect(state) {
        snapshotFlow { state.place.settledValue }.dropWhile { it == SheetPlace.Down }.filter { it == SheetPlace.Down }.collect { close() }
    }
    PredictiveBackHandler { progress ->
        try {
            progress.collect { event -> state.back.snapTo(event.progress) }
            close()
        } catch (cancellation: CancellationException) {
            scope.launch { state.back.animateTo(0f, SLIDE) }
            throw cancellation
        }
    }
}

/** The sheet itself, at the bottom of the window: dragged while it is on top, [content] under its handle. */
@Composable
private fun BoxScope.SheetPanel(state: SheetState, height: SheetHeight, onTop: Boolean, content: @Composable () -> Unit) {
    val fling = AnchoredDraggableDefaults.flingBehavior(state.place, animationSpec = SLIDE)
    val connection = remember(state, fling) { SheetScroll(state.place, fling) }
    val field = Sideline.colors.field
    val topWash = remember { mutableStateOf<(() -> Color)?>(null) }
    // Remembered as the compiler remembers a lambda written inline: a new one each composition would redraw the sheet.
    // The colour comes from the reader the content hands up through LocalSheetWash.
    val washed = remember(topWash, field) { Modifier.wash(top = { topWash.value?.invoke() ?: field }, field = field) }
    val look = when (height) {
        SheetHeight.Full -> SheetLook(Modifier.fillMaxSize(), field, washed, topWash, boundsContent = true)
        SheetHeight.Partial -> SheetLook(Modifier.fillMaxWidth(), Sideline.colors.sheet, Modifier, null, boundsContent = false)
    }
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .then(look.size)
            .sheetPlace(state)
            // A sheet on its way out takes no drags.
            .then(if (onTop) Modifier.nestedScroll(connection) else Modifier)
            .anchoredDraggable(state.place, Orientation.Vertical, enabled = onTop, flingBehavior = fling)
            .clip(SHAPE)
            .background(look.fill, SHAPE)
            .then(look.wash)
            .border(1.dp, Sideline.colors.hairline, SHAPE),
    ) {
        Handle()
        val bottomChrome = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        CompositionLocalProvider(LocalBottomChrome provides bottomChrome, LocalSheetWash provides look.washState) {
            // Bounded, so the content can fill it and pin a part to its bottom.
            if (look.boundsContent) Box(Modifier.weight(1f)) { content() } else content()
        }
    }
}

/** What a [SheetHeight] sets about the panel: its [size], its [fill], the [wash] over it and the state the content hands its wash up through ([washState]). */
private data class SheetLook(val size: Modifier, val fill: Color, val wash: Modifier, val washState: MutableState<(() -> Color)?>?, val boundsContent: Boolean)

/** The dialog window's own settings that [DialogProperties] does not reach. */
@Composable
private fun SheetWindow() {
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

/** The bar at the top of a sheet, as spec frames 9 and 12 draw it. */
@Composable
private fun Handle() {
    Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(width = 36.dp, height = 4.dp).background(Sideline.colors.track, CircleShape))
    }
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
        // Resting in its place with nothing left over: there is nothing to settle.
        if (available.y == 0f && place.offset == place.anchors.positionOf(place.currentValue)) return Velocity.Zero
        place.fling(fling, available.y)
        return available
    }
}

/** Moves the sheet as a fling of [velocity] on it would, and settles it in a place. */
private suspend fun AnchoredDraggableState<SheetPlace>.fling(fling: FlingBehavior, velocity: Float) {
    val state = this
    anchoredDrag { anchors ->
        val scope = object : ScrollScope {
            override fun scrollBy(pixels: Float): Float {
                val from = state.requireOffset()
                val to = (from + pixels).coerceIn(anchors.minPosition(), anchors.maxPosition())
                dragTo(to)
                return to - from
            }
        }
        with(fling) { scope.performFling(velocity) }
    }
}
