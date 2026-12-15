package app.sideline.radio.ui.podcasts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.BackHeader
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.PreloadImages
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.failure
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.panelRows
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.theme.Sideline

/** The spec's 40 px show art, in dp. Preloaded at the size it is drawn, so a row finds it decoded. */
private val SHOW_ROW_ART = 44.dp

// Show artwork runs to about 200 KB a piece, so only preload the first few screens.
private const val SHOWS_PRELOAD = 20

/** Every show, the most recently updated first, spec frame 16; a tap opens its page. */
@Composable
fun AllShowsScreen(
    state: AllShowsState,
    onBack: () -> Unit,
    onOpen: (PodcastShow) -> Unit,
    onRetry: () -> Unit,
    onRefresh: suspend () -> Unit,
) {
    val loaded = when (state) {
        is AllShowsState.Loaded -> state
        is AllShowsState.Refreshing -> state.shown
        AllShowsState.Loading, is AllShowsState.Failed -> null
    }
    if (loaded != null) {
        val artworkUrls = remember(loaded.shows) { loaded.shows.take(SHOWS_PRELOAD).mapNotNull { it.artworkUrl } }
        PreloadImages(artworkUrls, SHOW_ROW_ART, SHOW_ROW_ART, crop = true)
    }
    PullToRefresh(onRefresh, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = screenPadding()) {
            item(key = "header", contentType = "header") { BackHeader("All shows", onBack) }
            when (state) {
                AllShowsState.Loading -> message(key = "loading", text = "Loading the shows")
                is AllShowsState.Failed -> failure(what = "Could not load the shows", reason = state.reason, onRetry = onRetry)
                is AllShowsState.Loaded -> shows(state, onOpen)
                is AllShowsState.Refreshing -> shows(state.shown, onOpen)
            }
        }
    }
}

private fun LazyListScope.shows(state: AllShowsState.Loaded, onOpen: (PodcastShow) -> Unit) {
    refreshNotice(state.lastRefresh)
    if (state.shows.isEmpty()) message(key = "empty", text = "No shows right now")
    panelRows(state.shows, key = PodcastShow::id, contentType = { "show-row" }) { show ->
        ShowRow(show, onOpen = { onOpen(show) })
    }
}

/** Its artwork, title and school, and a chevron that says the whole row opens the show. */
@Composable
private fun ShowRow(show: PodcastShow, onOpen: () -> Unit) {
    val colors = Sideline.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 11.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(show.artworkUrl, size = SHOW_ROW_ART, corner = 7.dp)
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            BasicText(show.title.orEmpty(), style = Sideline.type.label.copy(color = colors.ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
            show.school?.let {
                BasicText(it, style = Sideline.type.caption.copy(color = colors.secondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(Icons.ChevronRight, colors.ink, Modifier.size(16.dp)) }
    }
}
