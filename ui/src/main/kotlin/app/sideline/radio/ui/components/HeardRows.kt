package app.sideline.radio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sideline.radio.data.HeardSoFar
import app.sideline.radio.data.ListeningHistory
import app.sideline.radio.data.heardOf
import kotlinx.coroutines.flow.map
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.toDuration

/** How much of each replay and episode the listener has heard, by its id, which its rows say: none until the history is read. */
val LocalHeard = compositionLocalOf { emptyMap<String, HeardSoFar>() }

private const val SEPARATOR = " · "

/** Gives the rows of [content] what [history] keeps of them ([LocalHeard]). Only the rows that read it are drawn again as it changes. */
@Composable
fun ProvideHeard(history: ListeningHistory, content: @Composable () -> Unit) {
    val heard by remember(history) { history.entries.map(::heardOf) }.collectAsStateWithLifecycle(initialValue = emptyMap())
    CompositionLocalProvider(LocalHeard provides heard, content = content)
}

/**
 * A row's second [line] with what was [heard] of its item first, where a long line cannot cut it off:
 * "19 min left · Football · Dec 3". Such a line is longer, so it may take two lines ([heardLineLimit]), and then its last
 * part, the date, stays whole and no line starts with a dot.
 */
fun heardLine(line: String, heard: HeardSoFar?): String {
    val said = when (heard) {
        null -> return line
        HeardSoFar.Whole -> "Heard"
        is HeardSoFar.Part -> timeLeft(heard.left)
    }
    val whole = listOfNotNull(said, line.ifEmpty { null }).joinToString(SEPARATOR)
    val last = whole.substringAfterLast(SEPARATOR)
    val head = whole.dropLast(last.length).replace(oldValue = SEPARATOR, newValue = "$NO_BREAK_SPACE· ")
    return head + last.replace(oldChar = ' ', newChar = NO_BREAK_SPACE)
}

/** How many lines a row's second line may take: see [heardLine]. */
fun heardLineLimit(heard: HeardSoFar?): Int = if (heard == null) 1 else 2

/** "19 min left", "1 hr 5 min left". Rounded up: an item with less than half a minute left counts as finished. */
fun timeLeft(left: Duration): String {
    val minutes = ceil(left.toDouble(DurationUnit.MINUTES)).toLong()
    return minutes.toDuration(DurationUnit.MINUTES).toComponents { hours, minutesOfHour, _, _ ->
        when {
            hours == 0L -> "$minutes min left"
            minutesOfHour == 0 -> "$hours hr left"
            else -> "$hours hr $minutesOfHour min left"
        }
    }
}
