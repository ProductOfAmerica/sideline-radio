package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline

internal val SidewaysSaver = listSaver<SidewaysRows, Any>(
    save = { rows -> rows.spots().flatMap { (name, spot) -> listOf(name, spot.index, spot.offset) } },
    restore = { saved -> SidewaysRows(saved.chunked(3).associate { (name, index, offset) -> name as String to Spot(index = index as Int, offset = offset as Int) }) },
)

/** A column of rows is at least this wide: about 340 dp, and a phone sideways has 330 a column beside its camera and buttons. */
private val COLUMN_LEAST = 320.dp

private const val MOST_COLUMNS = 3

/** Between two columns: each row has its own 20 dp at both sides besides. */
private val COLUMN_GAP = 8.dp

/** The content types of the items that stand in a column each; every other item spans them all. */
private val COLUMN_ITEMS = setOf("broadcast-row", "episode-row", "school-row", "show-row", "team-grid-row")

/** The column items whose titles take one line or two. The other rows are all of one height, and a team grid hangs from its top. */
private val LEVELLED_ITEMS = setOf("broadcast-row", "episode-row")

/** What a ListRow adds to its lines of text: 9 dp over, 9 under, and 2 between its title and its quiet line. */
private val ROW_AROUND_TEXT = 20.dp

private val PlaceSaver = listSaver<FeedPlace, Int>(
    save = { place -> place.spot().let { spot -> listOf(spot.index, spot.offset) } },
    restore = { (index, offset) -> FeedPlace(Spot(index = index, offset = offset)) },
)

/** The feed's [SidewaysRows]; null outside a [Feed]. */
private val LocalSidewaysRows = staticCompositionLocalOf<SidewaysRows?> { null }

/** Where a feed is scrolled: its first item showing, and how many pixels of that item are past the top. */
internal data class Spot(val index: Int, val offset: Int)

/** A screen's scrolling rows, in one column or several, as the screen reads and scrolls them. Main thread only. */
internal sealed interface FeedState {
    /** Where it is scrolled. */
    val spot: Spot

    /** The first item showing, which in a grid stands first on its line: what holds the view where it is. */
    val top: Spot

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
    override val top: Spot get() = spot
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
            return if (onFirstLine) top.copy(index = opened.index) else top
        }
    override val top: Spot get() = Spot(index = grid.firstVisibleItemIndex, offset = grid.firstVisibleItemScrollOffset)
    override val firstKey: Any? get() = grid.layoutInfo.visibleItemsInfo.firstOrNull { item -> item.index == grid.firstVisibleItemIndex }?.key
    override val isScrollInProgress: Boolean get() = grid.isScrollInProgress

    override fun requestScrollTo(spot: Spot) = grid.requestScrollToItem(index = spot.index, scrollOffset = spot.offset)

    override suspend fun scrollToTop() = grid.scrollToItem(index = 0)

    override suspend fun animateScrollToTop() = grid.animateScrollToItem(index = 0)
}

/**
 * The scroll of a feed's rows that go sideways, by name, [saved] by an earlier layout. A list and a grid save their items'
 * state apart, so what an item saved in one is not found in the other.
 */
internal class SidewaysRows(private val saved: Map<String, Spot> = emptyMap()) {
    private val rows = mutableMapOf<String, LazyListState>()

    fun row(name: String): LazyListState = rows.getOrPut(name) {
        val spot = saved[name] ?: Spot(index = 0, offset = 0)
        LazyListState(firstVisibleItemIndex = spot.index, firstVisibleItemScrollOffset = spot.offset)
    }

    fun spots(): Map<String, Spot> = saved + rows.mapValues { (_, row) -> Spot(index = row.firstVisibleItemIndex, offset = row.firstVisibleItemScrollOffset) }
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
    // Here, over both layouts, so that they save it under the one key.
    val sideways = rememberSaveable(saver = SidewaysSaver) { SidewaysRows() }
    CompositionLocalProvider(LocalSidewaysRows provides sideways) {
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
}

/** The scroll of the row called [name] that goes sideways, kept by the [Feed] it is in, in however many columns. */
@Composable
internal fun rememberSidewaysRow(name: String): LazyListState = LocalSidewaysRows.current?.row(name) ?: rememberLazyListState()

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
                // Centred, so that logos and end marks are level across a line.
                line.forEachIndexed { column, row -> row.place(x = column * (width + gap), y = top + (height - row.height) / 2) }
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

/**
 * A grid cell's [content]. A grid cannot stretch a line's items to one height, so [LEVELLED_ITEMS] are each at least as tall
 * as a row of a two-line title and a quiet line, and their logos and end marks are level across a line.
 */
@Composable
private fun LevelledCell(contentType: Any?, content: @Composable () -> Unit) {
    if (contentType !in LEVELLED_ITEMS) {
        content()
        return
    }
    val type = Sideline.type
    val least = with(LocalDensity.current) { type.rowTitle.lineHeight.toDp() * 2 + type.rowLine.lineHeight.toDp() } + ROW_AROUND_TEXT
    Box(Modifier.heightIn(min = least), propagateMinConstraints = true) { content() }
}

/** What of a feed outlives its layout: the spot [saved], until a feed is [shown] and has its own. */
private class FeedPlace(private val saved: Spot) {
    var shown: FeedState? = null

    fun spot(): Spot = shown?.spot ?: saved
}

/** A list as a grid draws it, so that a screen lists its items once for both. */
private class ColumnedList(private val grid: LazyGridScope) : LazyListScope {
    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        grid.item(key = key, span = { spanOf(contentType) }, contentType = contentType) { LevelledCell(contentType) { Cell.content() } }
    }

    override fun items(count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?, itemContent: @Composable LazyItemScope.(index: Int) -> Unit) {
        grid.items(count, key = key, span = { index -> spanOf(contentType(index)) }, contentType = contentType) { index -> LevelledCell(contentType(index)) { Cell.itemContent(index) } }
    }
}

/** A grid's cell as a list's item. No row of the app sizes or animates itself by the list, so these do the least. */
private object Cell : LazyItemScope {
    override fun Modifier.fillParentMaxSize(fraction: Float): Modifier = fillMaxWidth(fraction)

    override fun Modifier.fillParentMaxWidth(fraction: Float): Modifier = fillMaxWidth(fraction)

    override fun Modifier.fillParentMaxHeight(fraction: Float): Modifier = this
}

private fun LazyGridItemSpanScope.spanOf(contentType: Any?): GridItemSpan = GridItemSpan(if (contentType in COLUMN_ITEMS) 1 else maxLineSpan)
