package app.sideline.radio.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/** At each of [asked], a screen's tab tapped while selected (Navigator.reselected), scrolls [list] to its top. */
@Composable
internal fun ScrollToTopWhenAsked(asked: Flow<Unit>, list: LazyListState) {
    LaunchedEffect(asked, list) { asked.collectEachScroll { list.animateScrollToItem(0) } }
}

/**
 * Runs [scroll] at each of this flow's values, each in a child of the collector: a finger on the list cancels the scroll
 * under way, which must not end the collecting.
 */
internal suspend fun <T> Flow<T>.collectEachScroll(scroll: suspend () -> Unit) = collectLatest { scroll() }
