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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.ArtworkHeroCard
import app.sideline.radio.ui.components.BackHeader
import app.sideline.radio.ui.components.ChevronRow
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.PreloadImages
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.failure
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.theme.Sideline

/** kit.js's 44 px show art, in dp. Preloaded at the size it is drawn, so a row finds it decoded. */
private val SHOW_ROW_ART = 44.dp

/** A fifth of the art, as kit.css rounds .art. */
private val ART_CORNER = SHOW_ROW_ART * 0.2f

// Show artwork runs to about 200 KB a piece, so only preload the first few screens.
private const val SHOWS_PRELOAD = 20

/** Every show, the most recently updated first, as a flat list of chevron rows; a tap opens its page. */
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
    items(state.shows, key = PodcastShow::id, contentType = { "show-row" }) { show ->
        ShowRow(show, onOpen = { onOpen(show) })
    }
}

/** kit.js's chevRow for a show: its artwork (kit.css's .artnone when it has none), title and school, and a chevron. */
@Composable
private fun ShowRow(show: PodcastShow, onOpen: () -> Unit) {
    ChevronRow(show.title.orEmpty(), onOpen, line = show.school, slim = false, lead = { ShowArt(show.artworkUrl) })
}

/** [url] at the size [PreloadImages] asked for, or without any, kit.css's .artnone: an outline square with headphones. */
@Composable
private fun ShowArt(url: String?) {
    if (url == null) ArtworkHeroCard(artworkUrl = null, isLive = false, fullBleed = true, heroSize = SHOW_ROW_ART) else Artwork(url, size = SHOW_ROW_ART, corner = ART_CORNER)
}
