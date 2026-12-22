package app.sideline.radio.ui.live

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import app.sideline.radio.data.Matchup
import app.sideline.radio.lists.LiveDay
import app.sideline.radio.rules.Load

/**
 * Keeps [list] where it is when the first row on screen moves to another section of [state]'s list, as a game starting or
 * ending moves it: a lazy list otherwise follows that row's key, and the view goes with it.
 */
@Composable
internal fun KeepPlaceAsRowsMove(list: LazyListState, state: LiveState) {
    val sections = remember(state) { sections(state) }
    // The sections of the rows last composed.
    val drawn = remember { HashMap(sections) }
    // After the composition and before the list measures the new rows, so the layout read is the old rows'.
    SideEffect {
        val first = list.layoutInfo.visibleItemsInfo.firstOrNull { item -> item.index == list.firstVisibleItemIndex }?.key
        if (!list.isScrollInProgress && movedSection(row = first, before = drawn, after = sections)) {
            list.requestScrollToItem(index = list.firstVisibleItemIndex, scrollOffset = list.firstVisibleItemScrollOffset)
        }
        drawn.clear()
        drawn.putAll(sections)
    }
}

/** Whether [row], a list item's key, was a row [before] and is one [after], under another section. */
internal fun movedSection(row: Any?, before: Map<String, String>, after: Map<String, String>): Boolean {
    val was = before[row] ?: return false
    val now = after[row] ?: return false
    return was != now
}

/** The section each row of the list [state] shows is under, by the row's id. */
internal fun sections(state: LiveState): Map<String, String> = when (state.day) {
    LiveDay.Today -> (state.today as? Load.Loaded)?.value?.let { today ->
        under("mine", today.mine) + under("onAir", today.onAir) + under("later", today.later) + under("finished", today.finished)
    }

    LiveDay.Upcoming -> (state.upcoming as? Load.Loaded)?.value?.let { week ->
        week.days.fold(under("mine", week.mine)) { rows, day -> rows + under(day.date.toString(), day.rows) }
    }
}.orEmpty()

private fun under(section: String, rows: List<Matchup>): Map<String, String> = rows.associate { row -> row.id to section }
