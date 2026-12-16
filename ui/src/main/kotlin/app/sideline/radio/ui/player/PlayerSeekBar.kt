package app.sideline.radio.ui.player

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.components.TOUCH_TARGET
import app.sideline.radio.ui.theme.Sideline
import kotlin.time.Duration

private val THUMB_RADIUS = 8.dp

@Composable
internal fun StaticHorizonTrack(isLive: Boolean, onAir: Boolean) {
    val colors = Sideline.colors
    Box(
        Modifier
            .fillMaxWidth()
            .height(TOUCH_TARGET)
            .drawBehind {
                val edge = THUMB_RADIUS.toPx()
                val centerY = size.height / 2
                val stroke = 4.dp.toPx()
                val endX = size.width - edge
                drawLine(color = colors.track, start = Offset(edge, centerY), end = Offset(endX, centerY), strokeWidth = stroke, cap = StrokeCap.Round)
                if (isLive && onAir) {
                    drawLine(color = colors.listened, start = Offset(edge, centerY), end = Offset(endX, centerY), strokeWidth = stroke, cap = StrokeCap.Round)
                    drawCircle(colors.onAir, 5.dp.toPx(), Offset(endX, centerY))
                }
            },
    )
}

/** Where the time under the seek bar points: the playhead, or while [dragFraction] is set, where the drag would land. */
internal fun shownPosition(dragFraction: Float?, position: Duration, duration: Duration): Duration = (dragFraction?.let { duration * it.toDouble() } ?: position).coerceIn(Duration.ZERO, duration)

/** Tap or drag to seek. While dragging it follows the finger, held in [drag]; the seek happens on release. */
@Composable
internal fun SeekTrack(position: Duration, duration: Duration, drag: MutableState<Float?>, onSeek: (Duration) -> Unit) {
    val colors = Sideline.colors
    // Null when no drag is under way. A drag cut short by the track leaving the screen leaves nothing behind.
    var dragFraction by drag
    DisposableEffect(drag) { onDispose { drag.value = null } }
    // A live window's length changes as it plays; the gesture handlers must use today's value.
    val length by rememberUpdatedState(duration)
    val seek by rememberUpdatedState(onSeek)
    val fraction = dragFraction ?: if (duration > Duration.ZERO) (position / duration).toFloat().coerceIn(0f, 1f) else 0f
    Box(
        Modifier
            .fillMaxWidth()
            // The touch height; the track is drawn across its middle.
            .height(TOUCH_TARGET)
            .pointerInput(Unit) {
                detectTapGestures { seek(length * fractionAt(touchX = it.x, width = size.width.toFloat(), thumbRadius = THUMB_RADIUS.toPx()).toDouble()) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragFraction = fractionAt(touchX = it.x, width = size.width.toFloat(), thumbRadius = THUMB_RADIUS.toPx()) },
                    onDragEnd = {
                        dragFraction?.let { seek(length * it.toDouble()) }
                        dragFraction = null
                    },
                    onDragCancel = { dragFraction = null },
                ) { change, _ -> dragFraction = fractionAt(touchX = change.position.x, width = size.width.toFloat(), thumbRadius = THUMB_RADIUS.toPx()) }
            }
            .progressSemantics(fraction)
            .semantics {
                setProgress { target ->
                    seek(length * target.coerceIn(0f, 1f).toDouble())
                    true
                }
            }
            .drawBehind {
                val thumb = THUMB_RADIUS.toPx()
                val centerY = size.height / 2
                val thumbX = thumb + (size.width - 2 * thumb) * fraction
                val stroke = 4.dp.toPx()
                drawLine(color = colors.track, start = Offset(thumb, centerY), end = Offset(size.width - thumb, centerY), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(color = colors.ink, start = Offset(thumb, centerY), end = Offset(thumbX, centerY), strokeWidth = stroke, cap = StrokeCap.Round)
                drawCircle(colors.ink, thumb, Offset(thumbX, centerY))
            },
    )
}

/** Where along the track [touchX] falls, 0 to 1. The track starts and ends a [thumbRadius] in from the edges. */
private fun fractionAt(touchX: Float, width: Float, thumbRadius: Float): Float = ((touchX - thumbRadius) / (width - 2 * thumbRadius)).coerceIn(0f, 1f)
