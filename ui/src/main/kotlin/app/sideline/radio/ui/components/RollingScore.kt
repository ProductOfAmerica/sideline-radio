package app.sideline.radio.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.util.lerp
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds

/** A side's color as it takes or loses the lead. */
private val LEAD_FADE = tween<Color>(durationMillis = 200)

/** A digit's way into the line: a spring with no bounce, there in about a third of a second. */
private val DIGIT_ROLL = TargetBasedAnimation(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow), Float.VectorConverter, initialValue = 0f, targetValue = 1f)

/** How long after the changed digit to its right a changed digit starts. */
private val STAGGER = 40.milliseconds

/**
 * The roll of a score from [from] to [to], two different numbers: each digit that changes leaves the line as its new one
 * comes into it, the rightmost first. To a greater number ([up]) the old digit leaves upward and the new one comes from
 * below; to a smaller one, the other way. Made by [scoreRoll].
 */
internal class ScoreRoll(val from: String, val to: String, private val up: Boolean) {
    /** How many digit places the two numbers have between them, counted from the right. */
    val places: Int = maxOf(from.length, to.length)

    /** The places whose digit changes, counted from the right (0 is the units), in the order they move. */
    val moving: List<Int> = (0 until places).filter { place -> from.getOrNull(from.lastIndex - place) != to.getOrNull(to.lastIndex - place) }

    /** How long the whole roll takes. */
    val time: Duration = DIGIT_ROLL.durationNanos.nanoseconds + STAGGER * (moving.size - 1)

    /** How far the [order]th of [moving] has come [elapsed] into the roll: 0 with the old digit in the line, 1 with the new. */
    fun rolled(order: Int, elapsed: Duration): Float = DIGIT_ROLL.getValueFromNanos((elapsed - STAGGER * order).inWholeNanoseconds.coerceAtLeast(0))

    /** Where the old digit stands once [rolled] that far, in line heights down from the line. */
    fun leaving(rolled: Float): Float = if (up) -rolled else rolled

    /** Where the new digit stands once [rolled] that far, in line heights down from the line. */
    fun coming(rolled: Float): Float = if (up) 1 - rolled else rolled - 1
}

/** The roll from [from] to [to]; null when they are not two different numbers, and the score then simply changes. */
internal fun scoreRoll(from: String, to: String): ScoreRoll? {
    val before = from.toIntOrNull() ?: return null
    val after = to.toIntOrNull() ?: return null
    return if (before == after) null else ScoreRoll(from, to, up = after > before)
}

/**
 * A side's score in a lockup: [number] in [style], its [color] fading from the one before. When the number changes and
 * [rolls] says the change is a play just heard ([isJustHeard]), its
 * digits roll ([ScoreRoll]) and its width follows, so that what stands beside it glides. The text is the new number from
 * the start, so a screen reader has that and nothing else; what moves is read as it is laid out and drawn.
 */
@Composable
internal fun RollingScore(number: String, style: TextStyle, color: Color, rolls: Boolean, modifier: Modifier = Modifier) {
    val shade = animateColorAsState(color, LEAD_FADE, label = "lead")
    val rolling = rememberRolling(number, style, rolls)
    BasicText(
        number,
        modifier = modifier.rolling(rolling) { shade.value },
        style = style.copy(color = color),
        maxLines = 1,
        color = { shade.value },
    )
}

/** A [roll] under way, with the layouts of its two numbers. [run] moves it, and layout and draw read how far it is. */
@Stable
private class Rolling(val roll: ScoreRoll, val from: TextLayoutResult, val to: TextLayoutResult) {
    val elapsed: Duration get() = roll.time * share.toDouble()

    val done: Boolean get() = share == 1f

    private var share by mutableFloatStateOf(0f)

    suspend fun run() {
        val clock = tween<Float>(durationMillis = roll.time.inWholeMilliseconds.toInt(), easing = LinearEasing)
        animate(initialValue = 0f, targetValue = 1f, animationSpec = clock) { value, _ -> share = value }
    }

    /** The score's width now, on its way from the old number's to [settled] with the first digit to move. */
    fun width(settled: Int): Int = lerp(from.size.width, settled, roll.rolled(order = 0, elapsed))
}

/** The number this score showed last, kept to roll from. Not state: writing it composes nothing. */
private data class LastShown(var number: String)

/** The roll from the number shown before [number] to it; null for the first one shown, and for a change that does not roll ([rolls]). */
@Composable
private fun rememberRolling(number: String, style: TextStyle, rolls: Boolean): Rolling? {
    val measurer = rememberTextMeasurer()
    val last = remember { LastShown(number) }
    val rolling = remember(number) {
        scoreRoll(from = last.number, to = number)?.takeIf { rolls }?.let { roll -> Rolling(roll, from = measurer.measure(roll.from, style, maxLines = 1), to = measurer.measure(roll.to, style, maxLines = 1)) }
    }
    SideEffect { last.number = number }
    LaunchedEffect(rolling) { rolling?.run() }
    return rolling
}

/**
 * While [rolling] is under way, this is as wide as the roll says, the text ending at its right, and is drawn digit by
 * digit, the old ones in [color]. Before and after, the text is laid out and drawn as it is.
 */
private fun Modifier.rolling(rolling: Rolling?, color: () -> Color): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val width = rolling?.width(placeable.width) ?: placeable.width
    layout(width = width, height = placeable.height) { placeable.place(x = width - placeable.width, y = 0) }
}.drawWithContent {
    if (rolling == null || rolling.done) drawContent() else drawRoll(rolling, color())
}

/** The number mid roll, place by place. */
private fun ContentDrawScope.drawRoll(rolling: Rolling, color: Color) {
    val elapsed = rolling.elapsed
    repeat(rolling.roll.places) { place -> drawPlace(rolling, place, elapsed, color) }
}

/**
 * The digit at [place] from the right, clipped to its column and the line: as it stands when it does not change, else the
 * old one leaving and the new one coming.
 */
private fun ContentDrawScope.drawPlace(rolling: Rolling, place: Int, elapsed: Duration, color: Color) {
    val roll = rolling.roll
    val order = roll.moving.indexOf(place)
    val rolled = if (order < 0) 1f else roll.rolled(order, elapsed)
    rolling.to.column(place)?.let { column ->
        clipRect(left = column.start, right = column.endInclusive) {
            translate(top = roll.coming(rolled) * size.height) { this@drawPlace.drawContent() }
        }
    }
    if (order < 0) return
    // The old number ends where the new one does, its digits being as wide.
    val left = size.width - rolling.from.size.width
    rolling.from.column(place)?.let { column ->
        clipRect(left = left + column.start, right = left + column.endInclusive) {
            translate(top = roll.leaving(rolled) * size.height) { drawText(rolling.from, color, topLeft = Offset(x = left, y = 0f)) }
        }
    }
}

/**
 * The column of the digit at [place] from the right of this number's layout, open past the number's own ends, where a
 * glyph may reach out of its box. Null where it has no digit there.
 */
private fun TextLayoutResult.column(place: Int): ClosedFloatingPointRange<Float>? {
    val index = layoutInput.text.lastIndex - place
    if (index < 0) return null
    val box = getBoundingBox(index)
    val reach = size.height.toFloat()
    val start = if (index == 0) box.left - reach else box.left
    val end = if (place == 0) box.right + reach else box.right
    return start..end
}
