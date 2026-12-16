package app.sideline.radio.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.sideline.radio.rules.invalidTransition
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.launch

/** How far a pull must reach, after [RESISTANCE], for a release to refresh. */
private val THRESHOLD = 64.dp

/** The spinner moves half as far as the finger, so a refresh takes a deliberate pull. */
private const val RESISTANCE = 0.5f

private const val FULL_SWEEP = 300f

/**
 * Pull the list in [content] down from its top to run [onRefresh]. A small spinner fades in as
 * the finger pulls and turns until [onRefresh] returns. Compose Foundation has none of its own.
 */
@Composable
fun PullToRefresh(onRefresh: suspend () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val refresh by rememberUpdatedState(onRefresh)
    val threshold = with(LocalDensity.current) { THRESHOLD.toPx() }
    var pull by remember { mutableStateOf<Pull>(Pull.Idle) }
    val connection = remember(threshold) {
        object : NestedScrollConnection {
            // Moving back up while pulling takes back the pull before the list scrolls.
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val pulling = pull as? Pull.Pulling
                if (pulling == null || available.y >= 0f) return Offset.Zero
                val taken = maxOf(available.y, -pulling.distance)
                pull = pulling.next(PullEvent.Dragged(taken))
                return Offset(0f, taken)
            }

            // What a drag leaves over at the top of the list becomes the pull. A fling never starts one.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val draggedDown = source == NestedScrollSource.UserInput && available.y > 0f
                if (!draggedDown || pull == Pull.Refreshing) return Offset.Zero
                pull = pull.next(PullEvent.Dragged(available.y * RESISTANCE))
                return Offset(0f, available.y)
            }

            // Called as the finger lifts, with or without speed.
            override suspend fun onPreFling(available: Velocity): Velocity {
                val before = pull
                pull = before.next(PullEvent.Released(threshold))
                if (before is Pull.Pulling && pull == Pull.Refreshing) {
                    scope.launch { refreshUntilDone(refresh) { pull = pull.next(PullEvent.Finished) } }
                }
                // A release that ends a pull does not also fling the list.
                return if (before is Pull.Pulling) available else Velocity.Zero
            }
        }
    }
    Box(modifier.nestedScroll(connection)) {
        content()
        PullIndicator(pull, threshold)
    }
}

/** The pull ends however [refresh] does, so the spinner never outlives it: [onDone] runs when it returns or fails. */
private suspend fun refreshUntilDone(refresh: suspend () -> Unit, onDone: () -> Unit) {
    try {
        refresh()
    } finally {
        onDone()
    }
}

/** The spinner at the top of the box for [pull]: following the finger while pulling, turning while refreshing. */
@Composable
private fun BoxScope.PullIndicator(pull: Pull, threshold: Float) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 12.dp
    val modifier = Modifier.align(Alignment.TopCenter).padding(top = top)
    when (pull) {
        Pull.Idle -> Unit
        is Pull.Pulling -> PullingSpinner(pull, threshold, modifier)
        Pull.Refreshing -> RefreshingSpinner(modifier)
    }
}

@Composable
private fun PullingSpinner(pull: Pull.Pulling, threshold: Float, modifier: Modifier) {
    val progress = (pull.distance / threshold).coerceAtMost(1f)
    Spinner(sweep = progress * FULL_SWEEP, turn = 0f, alpha = progress, modifier)
}

@Composable
private fun RefreshingSpinner(modifier: Modifier) {
    val turn by rememberInfiniteTransition(label = "refresh").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 900, easing = LinearEasing)),
        label = "turn",
    )
    Spinner(sweep = FULL_SWEEP, turn = turn, alpha = 1f, modifier)
}

/** An open ring on a small panel-coloured disc, like the app's other round controls. */
@Composable
private fun Spinner(sweep: Float, turn: Float, alpha: Float, modifier: Modifier) {
    val colors = Sideline.colors
    Canvas(
        modifier
            .size(34.dp)
            .graphicsLayer {
                this.alpha = alpha
                rotationZ = turn
            }
            .background(colors.panel, CircleShape),
    ) {
        val inset = 10.dp.toPx()
        drawArc(
            color = colors.ink,
            startAngle = -90f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(size.width - 2 * inset, size.height - 2 * inset),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private sealed interface Pull {
    data object Idle : Pull

    /** [distance] is the pull so far in pixels, after [RESISTANCE]; always more than 0. */
    data class Pulling(val distance: Float) : Pull
    data object Refreshing : Pull
}

private sealed interface PullEvent {
    /** The pull grows or shrinks [by] pixels. */
    data class Dragged(val by: Float) : PullEvent

    /** The finger lifted. A pull of at least [threshold] pixels refreshes. */
    data class Released(val threshold: Float) : PullEvent
    data object Finished : PullEvent
}

private fun Pull.next(event: PullEvent): Pull = when (this) {
    is Pull.Idle -> nextWhileIdle(event)
    is Pull.Pulling -> continued(event)
    is Pull.Refreshing -> nextWhileRefreshing(event)
}

private fun Pull.Idle.nextWhileIdle(event: PullEvent): Pull = when (event) {
    // Only a drag down starts a pull; one that rounds to nothing leaves it idle.
    is PullEvent.Dragged -> if (event.by > 0f) Pull.Pulling(event.by) else Pull.Idle

    // Every lift of the finger, also when the list simply scrolled.
    is PullEvent.Released -> Pull.Idle

    PullEvent.Finished -> invalidTransition(this, event)
}

private fun Pull.Refreshing.nextWhileRefreshing(event: PullEvent): Pull = when (event) {
    is PullEvent.Dragged -> invalidTransition(this, event)

    // A scroll or fling of the list while it refreshes.
    is PullEvent.Released -> Pull.Refreshing

    PullEvent.Finished -> Pull.Idle
}

private fun pulledTo(distance: Float): Pull = if (distance > 0f) Pull.Pulling(distance) else Pull.Idle

private fun Pull.Pulling.continued(event: PullEvent): Pull = when (event) {
    is PullEvent.Dragged -> pulledTo(distance + event.by)
    is PullEvent.Released -> if (distance >= event.threshold) Pull.Refreshing else Pull.Idle
    PullEvent.Finished -> invalidTransition(this, event)
}
