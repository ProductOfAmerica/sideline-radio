package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A column of rows is at least this wide: about 340 dp, and a phone sideways has 330 a column beside its camera and buttons. */
private val COLUMN_LEAST = 320.dp

private const val MOST_COLUMNS = 3

/** Between two columns: each row has its own 20 dp at both sides besides. */
private val COLUMN_GAP = 8.dp

/** The content types of the items that stand in a column each; every other item spans them all. */
private val COLUMN_ITEMS = setOf("broadcast-row", "episode-row", "school-row", "show-row", "team-grid-row")

private val PlaceSaver = listSaver<FeedPlace, Int>(
    save = { place -> place.spot().let { spot -> listOf(spot.index, spot.offset) } },
    restore = { (index, offset) -> FeedPlace(Spot(index = index, offset = offset)) },
)

/** Where a feed is scrolled: its first item showing, and how many pixels of that item are past the top. */
internal data class Spot(val index: Int, val offset: Int)

/** A screen's scrolling rows, in one column or several, as the screen reads and scrolls them. Main thread only. */
internal sealed interface FeedState {
    /** Where it is scrolled. */
    val spot: Spot

    /** The key of the first item showing; null before any is measured. */
    val firstKey: Any?
    val isScrollInProgress: Boolean

    /** Lays the next frame out at [spot], whatever has moved. */
    fun requestScrollTo(spot: Spot)

    suspend fun scrollToTop()

    suspend fun animateScrollToTop()
}

/** A feed of one column: a LazyColumn's own [list]. */
internal class ListFeed(val list: LazyListState) : FeedState {
    override val spot: Spot get() = Spot(index = list.firstVisibleItemIndex, offset = list.firstVisibleItemScrollOffset)
    override val firstKey: Any? get() = list.layoutInfo.visibleItemsInfo.firstOrNull { item -> item.index == list.firstVisibleItemIndex }?.key
    override val isScrollInProgress: Boolean get() = list.isScrollInProgress

    override fun requestScrollTo(spot: Spot) = list.requestScrollToItem(index = spot.index, scrollOffset = spot.offset)

    override suspend fun scrollToTop() = list.scrollToItem(index = 0)

    override suspend fun animateScrollToTop() = list.animateScrollToItem(index = 0)
}

/** A feed of [columns]: a LazyVerticalGrid's own [grid], laid out at [opened]. */
internal class GridFeed(val grid: LazyGridState, val columns: Int, private val opened: Spot) : FeedState {
    // The item it was laid out at may stand mid-line. It is kept while its line is still the first, so that a turn of the
    // phone and back comes to the same row.
    override val spot: Spot
        get() {
            val shown = grid.layoutInfo.visibleItemsInfo
            val first = shown.firstOrNull { item -> item.index == grid.firstVisibleItemIndex }
            val onFirstLine = first != null && shown.any { item -> item.index == opened.index && item.row == first.row }
            return Spot(index = if (onFirstLine) opened.index else grid.firstVisibleItemIndex, offset = grid.firstVisibleItemScrollOffset)
        }
    override val firstKey: Any? get() = grid.layoutInfo.visibleItemsInfo.firstOrNull { item -> item.index == grid.firstVisibleItemIndex }?.key
    override val isScrollInProgress: Boolean get() = grid.isScrollInProgress

    override fun requestScrollTo(spot: Spot) = grid.requestScrollToItem(index = spot.index, scrollOffset = spot.offset)

    override suspend fun scrollToTop() = grid.scrollToItem(index = 0)

    override suspend fun animateScrollToTop() = grid.animateScrollToItem(index = 0)
}

/** How many columns of rows [content] holds: as many as fit, up to three. */
internal fun columnsFor(content: Dp): Int = (content / COLUMN_LEAST).toInt().coerceIn(1, MOST_COLUMNS)

/**
 * The state of a [Feed] laid out with [padding], in as many columns as the window holds. Its place is saved and carried to
 * the next layout: a list and a grid count the same items, so a turn of the phone or a resized window keeps it.
 */
@Composable
internal fun rememberFeed(padding: PaddingValues = screenPadding()): FeedState {
    val direction = LocalLayoutDirection.current
    val columns = columnsFor(windowWidth() - padding.calculateStartPadding(direction) - padding.calculateEndPadding(direction))
    val place = rememberSaveable(saver = PlaceSaver) { FeedPlace(Spot(index = 0, offset = 0)) }
    return remember(place, columns) { feedOf(columns, place.spot()).also { place.shown = it } }
}

/**
 * [content] as a scrolling feed: the very LazyColumn in one column, and in more a grid whose rows are read left to right
 * and then down, everything else spanning it.
 */
@Composable
internal fun Feed(state: FeedState, modifier: Modifier = Modifier, contentPadding: PaddingValues = screenPadding(), content: LazyListScope.() -> Unit) {
    when (state) {
        is ListFeed -> LazyColumn(modifier, state = state.list, contentPadding = contentPadding, content = content)

        is GridFeed -> LazyVerticalGrid(
            GridCells.Fixed(state.columns),
            modifier,
            state = state.grid,
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
        ) {
            ColumnedList(this).content()
        }
    }
}

/** [content]'s rows in as many columns as their width holds, read left to right and then down, as a [Feed]'s are. */
@Composable
internal fun InColumns(content: @Composable () -> Unit) {
    Layout(content) { measurables, constraints ->
        val columns = columnsFor(constraints.maxWidth.toDp())
        val gap = COLUMN_GAP.roundToPx()
        val width = (constraints.maxWidth - gap * (columns - 1)) / columns
        val lines = measurables.map { row -> row.measure(Constraints.fixedWidth(width)) }.chunked(columns)
        val heights = lines.map { line -> line.maxOf { row -> row.height } }
        layout(width = constraints.maxWidth, height = heights.sum()) {
            var top = 0
            lines.zip(heights).forEach { (line, height) ->
                line.forEachIndexed { column, row -> row.place(x = column * (width + gap), y = top) }
                top += height
            }
        }
    }
}

private fun feedOf(columns: Int, spot: Spot): FeedState = if (columns == 1) {
    ListFeed(LazyListState(firstVisibleItemIndex = spot.index, firstVisibleItemScrollOffset = spot.offset))
} else {
    GridFeed(LazyGridState(firstVisibleItemIndex = spot.index, firstVisibleItemScrollOffset = spot.offset), columns, spot)
}

/** What of a feed outlives its layout: the spot [saved], until a feed is [shown] and has its own. */
private class FeedPlace(private val saved: Spot) {
    var shown: FeedState? = null

    fun spot(): Spot = shown?.spot ?: saved
}

/** A list as a grid draws it, so that a screen lists its items once for both. */
private class ColumnedList(private val grid: LazyGridScope) : LazyListScope {
    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        grid.item(key = key, span = { spanOf(contentType) }, contentType = contentType) { Cell.content() }
    }

    override fun items(count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?, itemContent: @Composable LazyItemScope.(index: Int) -> Unit) {
        grid.items(count, key = key, span = { index -> spanOf(contentType(index)) }, contentType = contentType) { index -> Cell.itemContent(index) }
    }
}

/** A grid's cell as a list's item. No row of the app sizes or animates itself by the list, so these do the least. */
private object Cell : LazyItemScope {
    override fun Modifier.fillParentMaxSize(fraction: Float): Modifier = fillMaxWidth(fraction)

    override fun Modifier.fillParentMaxWidth(fraction: Float): Modifier = fillMaxWidth(fraction)

    override fun Modifier.fillParentMaxHeight(fraction: Float): Modifier = this
}

private fun LazyGridItemSpanScope.spanOf(contentType: Any?): GridItemSpan = GridItemSpan(if (contentType in COLUMN_ITEMS) 1 else maxLineSpan)
