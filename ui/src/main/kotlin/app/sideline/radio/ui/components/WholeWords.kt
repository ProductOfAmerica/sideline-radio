package app.sideline.radio.ui.components

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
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
    return remember(style.fontSize) { WholeWords(style.fontSize) }
}

/** Where each word of [text] starts and ends: a line may break at a space, never at a no-break space. */
internal fun words(text: String): List<IntRange> = Regex("[^ \n]+").findAll(text).map { it.range }.toList()

/** How much of its size a text keeps so that its longest word, [longest] wide, fits in [room]. */
internal fun shrink(longest: Int, room: Int): Float = if (longest <= room) 1f else room * SPARE / longest

/** The largest size up to [size] at which each word of a text fits on one line of its width. */
private data class WholeWords(private val size: TextUnit) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        if (!constraints.hasBoundedWidth) return size
        val longest = words(text.text).maxOfOrNull { word -> performLayout(Constraints(), text.subSequence(startIndex = word.first, endIndex = word.last + 1), size).size.width } ?: return size
        val share = shrink(longest = longest, room = constraints.maxWidth)
        return if (share == 1f) size else (size.toPx() * share).toSp()
    }
}
