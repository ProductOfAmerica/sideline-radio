package app.sideline.radio.ui.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.ui.components.TOUCH_TARGET
import app.sideline.radio.ui.theme.Sideline
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit

/** kit.css's .track: the radius of the 14 dp thumb, and the track's inset from the sides. */
internal val THUMB_RADIUS = 7.dp

/** The thumb while a finger is on the track, which springs to it. */
private val THUMB_PRESSED_RADIUS = 11.dp
private val THUMB_SPRING = spring<Dp>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)

// kit.css's .track: a 4 dp line on a faint white ground, the heard part and the thumb white.
private val LINE = 4.dp

/** How far above the finger the scrub's readout stands. */
private val READOUT_GAP = 24.dp
private val READOUT_CORNER = 16.dp

/** The ring around the thumb while the seek bar has the keyboard's focus: its line, and its distance from the thumb. */
private val FOCUS_RING = 2.dp
private val FOCUS_RING_GAP = 5.dp

/** kit.css's .track with no thumb, for a stream that cannot be seeked: drawn [full] for a live stream, else empty. */
@Composable
internal fun StaticTrack(full: Boolean) {
    val colors = Sideline.colors
    Box(
        Modifier
            .fillMaxWidth()
            .height(TOUCH_TARGET)
            .drawBehind {
                val centerY = size.height / 2
                val stroke = LINE.toPx()
                val start = Offset(THUMB_RADIUS.toPx(), centerY)
                val end = Offset(size.width - THUMB_RADIUS.toPx(), centerY)
                drawLine(color = colors.progressTrack, start = start, end = end, strokeWidth = stroke, cap = StrokeCap.Round)
                if (full) drawLine(color = colors.ink, start = start, end = end, strokeWidth = stroke, cap = StrokeCap.Round)
            },
    )
}

/**
 * What the arrow [key] does on [player]'s seek bar: the skip [back] or [forward], and like that skip's button nothing
 * while it is off; null for any other key. A skip and not a seek, which the service would not hold at the live edge.
 */
internal fun arrowSkip(key: Key, player: NowPlaying, back: () -> Unit, forward: () -> Unit): (() -> Unit)? = when (key) {
    Key.DirectionLeft -> {
        { if (player.canSeekBack()) back() }
    }

    Key.DirectionRight -> {
        { if (player.canSeekForward()) forward() }
    }

    else -> null
}

/** Where the time under the seek bar points: the playhead, or while a scrub has a [target], where its release would land. */
internal fun shownPosition(target: Duration?, position: Duration, duration: Duration): Duration = (target ?: position).coerceIn(Duration.ZERO, duration)

/**
 * The seek bar of [item], at [position] of [duration], a [live] window's being positions in the window. A tap seeks to
 * the tapped place. A drag scrubs, held in [scrub] and read out above the finger, and seeks on release: finer the
 * higher the finger is, and from the playhead when the finger takes the thumb. It takes the keyboard's focus, ringed
 * at the thumb, and a key does what [onKey] gives for it ([arrowSkip]).
 */
@Composable
internal fun SeekTrack(position: Duration, duration: Duration, item: String?, live: Boolean, scrub: MutableState<Scrub?>, onSeek: (Duration) -> Unit, onKey: (Key) -> (() -> Unit)?) {
    val colors = Sideline.colors
    // A scrub cut short by the track leaving the screen leaves nothing behind.
    DisposableEffect(scrub) { onDispose { scrub.value = null } }
    // A live window's length changes as it plays; the gesture and the semantics must use today's values.
    val length by rememberUpdatedState(duration)
    val playhead by rememberUpdatedState(position)
    val seek by rememberUpdatedState(onSeek)
    val haptics = LocalHapticFeedback.current
    val bar = remember(scrub, haptics) {
        ScrubBar(playhead = { playhead }, length = { length }, show = { scrub.value = it }, feel = haptics::performHapticFeedback)
    }
    var pressed by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    // Read where it is drawn, so the spring composes nothing.
    val thumb = animateDpAsState(if (pressed) THUMB_PRESSED_RADIUS else THUMB_RADIUS, THUMB_SPRING, "seekThumb")
    val shown = shownPosition(scrub.value?.target, position, duration)
    val fraction = if (duration > Duration.ZERO) (shown / duration).toFloat() else 0f
    Column(Modifier.fillMaxWidth()) {
        scrub.value?.let { ScrubReadout(it, duration, live) }
        Box(
            Modifier
                .fillMaxWidth()
                // The touch height; the track is drawn across its middle.
                .height(TOUCH_TARGET)
                // A new item calls a scrub under way off.
                .pointerInput(item) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        pressed = true
                        try {
                            awaitSeek(down, bar)?.let(seek)
                        } finally {
                            pressed = false
                            scrub.value = null
                        }
                    }
                }
                .keySteps(onKey, onFocus = { focused = it })
                .progressSemantics(value = shown.inSeconds(), valueRange = 0f..duration.inSeconds(), steps = talkBackSteps(duration))
                .semantics {
                    contentDescription = "Position"
                    stateDescription = spokenPosition(shown, duration, live)
                    setProgress { target ->
                        seek(target.toDouble().seconds.coerceIn(Duration.ZERO, length))
                        true
                    }
                }
                .drawBehind {
                    val inset = THUMB_RADIUS.toPx()
                    val centerY = size.height / 2
                    val thumbX = inset + (size.width - 2 * inset) * fraction
                    val stroke = LINE.toPx()
                    drawLine(color = colors.progressTrack, start = Offset(inset, centerY), end = Offset(size.width - inset, centerY), strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(color = colors.ink, start = Offset(inset, centerY), end = Offset(thumbX, centerY), strokeWidth = stroke, cap = StrokeCap.Round)
                    drawCircle(colors.ink, thumb.value.toPx(), Offset(thumbX, centerY))
                    if (focused) drawCircle(colors.ink, (thumb.value + FOCUS_RING_GAP).toPx(), Offset(thumbX, centerY), style = Stroke(FOCUS_RING.toPx()))
                },
        )
    }
}

/** Takes the keyboard's focus, which [onFocus] is told of, and does what [onKey] gives for a key pressed on it. */
private fun Modifier.keySteps(onKey: (Key) -> (() -> Unit)?, onFocus: (Boolean) -> Unit): Modifier = onKeyEvent { event ->
    val step = onKey(event.key) ?: return@onKeyEvent false
    // The release is taken too, so that it moves no focus.
    if (event.type == KeyEventType.KeyDown) step()
    true
}.onFocusChanged { state -> onFocus(state.isFocused) }.focusable()

/**
 * A scrub's readout, large and above the finger: the time it would seek to, in a [live] window as how far behind live,
 * and how fine it moves. It takes no height and draws over what is above the track, so nothing moves under the finger.
 * It rises with the finger up to the finest band.
 */
@Composable
private fun ScrubReadout(scrub: Scrub, duration: Duration, live: Boolean) {
    val colors = Sideline.colors
    val behind = duration - scrub.target
    val time = when {
        !live -> formatTime(scrub.target)
        behind < 1.seconds -> "Live"
        else -> "-" + formatTime(behind)
    }
    Column(
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(Constraints(maxWidth = constraints.maxWidth))
                val rise = (minOf(scrub.lift, ScrubBand.Finest.from) + READOUT_GAP).roundToPx()
                layout(width = constraints.maxWidth, height = 0) { placeable.place(x = (constraints.maxWidth - placeable.width) / 2, y = -placeable.height - rise) }
            }
            // The seek bar's own semantics say where it is.
            .clearAndSetSemantics {}
            .drawBehind { drawRoundRect(colors.toast, cornerRadius = CornerRadius(READOUT_CORNER.toPx())) }
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(time, style = Sideline.type.bigScore.copy(color = colors.ink, fontFeatureSettings = "tnum"))
        BasicText(scrub.band.hint(), style = Sideline.type.status.copy(color = colors.mutedOnWash))
    }
}

/** The readout's second line: how to get finer while a scrub is at its coarsest, else how fine it is. */
private fun ScrubBand.hint(): String = when (this) {
    ScrubBand.Full -> "Slide up for finer"
    ScrubBand.Fine -> "Fine"
    ScrubBand.Finest -> "Finest"
}

private fun Duration.inSeconds(): Float = toDouble(DurationUnit.SECONDS).toFloat()
