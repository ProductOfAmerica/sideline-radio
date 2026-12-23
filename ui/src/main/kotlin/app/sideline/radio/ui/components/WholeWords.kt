package app.sideline.radio.ui.components

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit

/** Kept under a line's width, so that rounding cannot push the longest word's last letter to a line of its own. */
private const val SPARE = 0.98f

/** Whether the listener asked for larger text than the design's, under which words may be too long for their lines. */
@Composable
internal fun largeText(): Boolean = LocalDensity.current.fontScale > 1f

/** The most lines a text takes: [atDesignSize] at the design's size, and as many as it needs at a larger one. */
@Composable
internal fun lines(atDesignSize: Int): Int = if (largeText()) Int.MAX_VALUE else atDesignSize

/**
 * For a BasicText of [style] in a narrow place: at larger text, a word longer than its line is drawn smaller rather than
 * split. Null at the design's size, where no word of the app's is that long.
 */
@Composable
internal fun wholeWords(style: TextStyle): TextAutoSize? {
    if (!largeText()) return null
    val measurer = rememberTextMeasurer()
    return remember(measurer, style) { WholeWords(measurer, style) }
}

/** [text] with each word on a line of its own: a line may break at a space, never at a no-break space. */
internal fun wordPerLine(text: AnnotatedString): AnnotatedString = AnnotatedString(text.text.replace(oldChar = ' ', newChar = '\n'), spanStyles = text.spanStyles)

/** How much of its size a text keeps so that its longest word, [longest] wide, fits in [room]. */
internal fun shrink(longest: Int, room: Int): Float = if (longest <= room) 1f else room * SPARE / longest

/** The largest size up to [style]'s at which each word of a text fits on one line of its width. */
private data class WholeWords(private val measurer: TextMeasurer, private val style: TextStyle) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        val size = style.fontSize
        if (!constraints.hasBoundedWidth || text.isBlank()) return size
        // The scope's performLayout lays out the text it was made with, whatever it is given. Unwrapped, a word to a line
        // is as wide as the longest, in one layout however many words: every row title is measured so as a list scrolls.
        val longest = measurer.measure(wordPerLine(text), style, softWrap = false).size.width
        val share = shrink(longest = longest, room = constraints.maxWidth)
        return if (share == 1f) size else (size.toPx() * share).toSp()
    }
}
