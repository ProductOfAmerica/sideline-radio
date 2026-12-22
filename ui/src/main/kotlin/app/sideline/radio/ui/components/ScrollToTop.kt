package app.sideline.radio.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.Flow

/** At each of [asked], a screen's tab tapped while selected (Navigator.reselected), scrolls [list] to its top. */
@Composable
internal fun ScrollToTopWhenAsked(asked: Flow<Unit>, list: LazyListState) {
    LaunchedEffect(asked, list) { asked.collect { list.animateScrollToItem(0) } }
}
