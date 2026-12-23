package app.sideline.radio.ui.player

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import app.sideline.radio.rules.PlayingScore
import kotlin.math.ceil

/** Keeps a score's spaces in the width of the part that holds them. */
private const val SPACE = "\u00A0"

/** A score's title in its parts: the two names, which give way for room, and their scores, which never do. */
internal data class ScoreTitle(val home: String, val homeScore: String, val away: String, val awayScore: String)

/** [PlayingScore.title], "Michigan 58, Louisville 51", taken apart by its scores. */
internal fun PlayingScore.titleParts(): ScoreTitle {
    val home = title.substringBefore(" $homeScore, ")
    val away = title.removePrefix("$home $homeScore, ").removeSuffix(" $awayScore")
    return ScoreTitle(home = home, homeScore = homeScore, away = away, awayScore = awayScore)
}

/**
 * The widths two names [first] and [second] wide get of [room]: their own when both fit, else the longer gives way
 * first, and two long ones have half each.
 */
internal fun nameWidths(room: Int, first: Int, second: Int): Pair<Int, Int> {
    val firstWidth = minOf(first, maxOf(room / 2, room - second))
    return firstWidth to minOf(second, room - firstWidth)
}

/** The mini player's title on one line: a [score]'s with both scores whole, its names cut short for room, else [title]. */
@Composable
internal fun MiniTitle(score: PlayingScore?, title: String, style: TextStyle) {
    if (score == null) {
        TitlePart(title, style)
        return
    }
    val parts = remember(score) { score.titleParts() }
    val measurer = rememberTextMeasurer()

    // A cut text is as wide as it was allowed to be, so a name is allowed what its cut line takes, with no gap after it.
    fun cutWidth(name: String, room: Int): Int {
        val line = measurer.measure(name, style, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = room))
        return ceil(line.getLineRight(0)).toInt().coerceAtMost(room)
    }
    Layout(
        content = {
            TitlePart(parts.home, style)
            TitlePart("$SPACE${parts.homeScore},$SPACE", style)
            TitlePart(parts.away, style)
            TitlePart("$SPACE${parts.awayScore}", style)
        },
        // Read as the one line it looks like.
        modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(score.title) },
    ) { (home, homeScore, away, awayScore), constraints ->
        val first = homeScore.measure(Constraints())
        val second = awayScore.measure(Constraints())
        val (homeWidth, awayWidth) = nameWidths(
            room = (constraints.maxWidth - first.width - second.width).coerceAtLeast(0),
            first = home.maxIntrinsicWidth(constraints.maxHeight),
            second = away.maxIntrinsicWidth(constraints.maxHeight),
        )
        val line = listOf(
            home.measure(Constraints(maxWidth = cutWidth(parts.home, homeWidth))),
            first,
            away.measure(Constraints(maxWidth = cutWidth(parts.away, awayWidth))),
            second,
        )
        val width = line.sumOf { part -> part.width }.coerceAtMost(constraints.maxWidth)
        layout(width = width, height = line.maxOf { part -> part.height }) {
            var left = 0
            line.forEach { part ->
                part.placeRelative(x = left, y = 0)
                left += part.width
            }
        }
    }
}

@Composable
private fun TitlePart(text: String, style: TextStyle) {
    BasicText(text, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
