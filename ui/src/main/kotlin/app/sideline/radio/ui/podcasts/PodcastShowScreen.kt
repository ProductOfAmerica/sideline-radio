package app.sideline.radio.ui.podcasts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.PodcastEpisode
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.toPodcastEpisode
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.invalidTransition
import app.sideline.radio.ui.components.ArtworkHeroCard
import app.sideline.radio.ui.components.BackHeader
import app.sideline.radio.ui.components.EpisodeRow
import app.sideline.radio.ui.components.Feed
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LabeledLink
import app.sideline.radio.ui.components.LinkButtons
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.PrimaryPill
import app.sideline.radio.ui.components.PublishStatusStrip
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.RingOnlyIndication
import app.sideline.radio.ui.components.RowTap
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.endsAboveChrome
import app.sideline.radio.ui.components.failure
import app.sideline.radio.ui.components.hapticClick
import app.sideline.radio.ui.components.listenHaptic
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.rememberFeed
import app.sideline.radio.ui.components.schoolWash
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.components.wash
import app.sideline.radio.ui.listen.loadOlder
import app.sideline.radio.ui.theme.Sideline

/** How many lines of the description show while it is folded. */
private const val FOLDED_LINES = 4

/** kit.js's show cover: 156 dp. */
private val COVER = 156.dp

/** The widest the description stands under the hero in a wide window. */
private val DESCRIPTION_WIDEST = 560.dp

/**
 * One show on a wash of the show's color: its artwork and title on the wash with no card, the white pill that plays (or
 * pauses) the newest episode, its links and description, and its episodes, newest first, 50 at a time.
 * [color] (none, no wash) is the one the page was opened with, until the show itself says. [loadedId] is the item the
 * player has loaded, which a tap on its episode's row opens the player for ([onPlay]). Stopped, its ring plays it on
 * ([onPlayLoaded]). [onPlayNewest] is the pill's tap. [playingId] is the item that plays, loading or rebuffering
 * included: its ring, or the pill, pauses it ([onPause]).
 */
@Composable
fun PodcastShowScreen(
    state: Load<ShowPage>,
    color: ArgbColor?,
    loadedId: String?,
    playingId: String?,
    onBack: () -> Unit,
    onPlay: (PodcastShow, PodcastEpisode) -> Unit,
    onPlayNewest: (PodcastShow, PodcastEpisode) -> Unit,
    onPlayLoaded: () -> Unit,
    onPause: () -> Unit,
    onLink: (String) -> Unit,
    onOlder: () -> Unit,
    onRetry: () -> Unit,
    onRefresh: suspend () -> Unit,
) {
    val colors = Sideline.colors
    val screenWash = ((state as? Load.Loaded)?.value?.show?.color ?: color)?.let(::schoolWash) ?: Wash.None
    val washed = screenWash != Wash.None
    // Remembered as the compiler remembers a lambda written inline: a new one each composition would redraw the page.
    val readWash = remember(screenWash) { { screenWash } }
    val wash = remember(readWash) { Modifier.wash(wash = readWash) }
    if (washed) PublishStatusStrip(readWash)

    CompositionLocalProvider(LocalMutedInk provides if (washed) colors.mutedOnWash else colors.secondary) {
        Box(Modifier.fillMaxSize()) {
            // From the top of the screen, as its page paints the same behind the status bar.
            Spacer(Modifier.fillMaxSize().then(wash))
            val padding = screenPadding()
            val feed = rememberFeed(padding)
            // Held over the feed: what an item saves is lost as the feed turns from a list to a grid or back.
            val fold = rememberSaveable { mutableStateOf(Fold.Fits) }
            PullToRefresh(onRefresh, Modifier.fillMaxSize()) {
                Feed(feed, Modifier.fillMaxSize().endsAboveChrome(), padding) {
                    item(key = "header", contentType = "header") { BackHeader(title = null, onBack) }
                    when (state) {
                        Load.Loading -> message(key = "loading", text = "Loading the show")
                        is Load.Failed -> failure(what = "Could not load this show", reason = state.reason, onRetry = onRetry)
                        is Load.Loaded -> show(state, loadedId, playingId, fold, ShowActions(onPlay, onPlayNewest, onPlayLoaded, onPause, onLink, onOlder))
                    }
                }
            }
        }
    }
}

/** What a tap on the show page does: an episode's row, the pill, the loaded ring, pause, a link, older episodes. */
private data class ShowActions(
    val onPlay: (PodcastShow, PodcastEpisode) -> Unit,
    val onPlayNewest: (PodcastShow, PodcastEpisode) -> Unit,
    val onPlayLoaded: () -> Unit,
    val onPause: () -> Unit,
    val onLink: (String) -> Unit,
    val onOlder: () -> Unit,
)

private fun LazyListScope.show(loaded: Load.Loaded<ShowPage>, loadedId: String?, playingId: String?, fold: MutableState<Fold>, actions: ShowActions) {
    val page = loaded.value
    val episodes = page.episodes.items.map(ContentItem::toPodcastEpisode)
    // What a tap on the newest episode's row does, so the pill is offered when that row plays.
    val newest = episodes.firstOrNull()?.takeIf { it.streamUrl != null }
    val links = listOfNotNull(page.show.appleLink?.let { url -> LabeledLink(label = "Apple Podcasts", url = url) }, page.show.spotifyLink?.let { url -> LabeledLink(label = "Spotify", url = url) })
    item(key = "hero", contentType = "hero") {
        ShowHero(page.show, newest, playingId, links, actions.onLink, onPlay = { episode -> actions.onPlayNewest(page.show, episode) }, onPause = actions.onPause)
    }
    page.description?.let { description -> item(key = "about", contentType = "show-description") { Description(description, fold) } }
    refreshNotice(loaded.lastRefresh)
    item(key = "label", contentType = "label") { SectionLabel(if (episodes.isEmpty()) "No episodes right now" else "Latest episodes") }
    if (episodes.isEmpty()) return
    items(episodes, key = PodcastEpisode::id, contentType = { "episode-row" }) { episode ->
        // No thumbnail, nor the show's name: the artwork and title above say both.
        EpisodeRow(episode, show = null, today = page.today, playing = episode.id == playingId, loaded = episode.id == loadedId, onPlay = { actions.onPlay(page.show, episode) }, onPause = actions.onPause, onPlayLoaded = actions.onPlayLoaded, withArt = false)
    }
    loadOlder(page.episodes.older, page.episodes.refreshing, "Could not load older episodes", actions.onOlder)
}

/**
 * kit.css's .show: the show's artwork, its title, school and number of episodes, centred on the wash, the white pill that
 * pauses [newest] while it is [playingId] and otherwise plays it ([onPlay]), and
 * the show's [links] as outline pills.
 */
// What the page's centre holds, each from its own source: the show, its newest, what plays, and the two taps.
@Suppress("LongParameterList")
@Composable
private fun ShowHero(
    show: PodcastShow,
    newest: PodcastEpisode?,
    playingId: String?,
    links: List<LabeledLink>,
    onLink: (String) -> Unit,
    onPlay: (PodcastEpisode) -> Unit,
    onPause: () -> Unit,
) {
    val colors = Sideline.colors
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ArtworkHeroCard(show.artworkUrl, isLive = false, fullBleed = true, heroSize = COVER)
        BasicText(
            show.title.orEmpty(),
            style = Sideline.type.bigHead.copy(color = colors.ink, textAlign = TextAlign.Center),
            modifier = Modifier.padding(top = 18.dp).semantics { heading() },
        )
        listOfNotNull(show.school, show.episodeCount?.let(::episodes)).takeIf { it.isNotEmpty() }?.let {
            BasicText(it.joinToString(" · "), style = Sideline.type.notice.copy(color = LocalMutedInk.current, textAlign = TextAlign.Center), modifier = Modifier.padding(top = 4.dp))
        }
        newest?.let { episode -> NewestPill(episode, playing = episode.id == playingId, onPlay, onPause) }
        if (links.isNotEmpty()) LinkButtons(links, onLink, Modifier.padding(top = 12.dp))
    }
}

/** The page's white pill: Pause while the newest episode plays, else Play newest. */
@Composable
private fun NewestPill(episode: PodcastEpisode, playing: Boolean, onPlay: (PodcastEpisode) -> Unit, onPause: () -> Unit) {
    val pill = Modifier.padding(top = 16.dp)
    val haptic = { listenHaptic(playing) }
    if (playing) {
        PrimaryPill("Pause", hapticClick(haptic, onPause), pill, icon = Icons.Pause)
    } else {
        PrimaryPill("Play newest", hapticClick(haptic) { onPlay(episode) }, pill, icon = Icons.Play, clickLabel = RowTap.Play.label)
    }
}

/** "211 episodes", as the API counts them. */
private fun episodes(count: Int): String = if (count == 1) "1 episode" else "$count episodes"

/** [FOLDED_LINES] lines; a tap on a longer text shows all of it, a second tap folds it again. */
@Composable
private fun Description(text: String, state: MutableState<Fold>) {
    var fold by state
    BasicText(
        text,
        style = Sideline.type.notice.copy(color = LocalMutedInk.current, textAlign = TextAlign.Center),
        maxLines = when (fold) {
            Fold.Fits, Fold.Folded -> FOLDED_LINES
            Fold.Unfolded -> Int.MAX_VALUE
        },
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { fold = fold.next(FoldEvent.LaidOut(cut = it.hasVisualOverflow)) },
        modifier = Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = DESCRIPTION_WIDEST).padding(start = 28.dp, end = 28.dp, top = 16.dp).clickable(
            interactionSource = null,
            // No shade, and a ring where a keyboard has it.
            indication = RingOnlyIndication,
            enabled = when (fold) {
                Fold.Fits -> false
                Fold.Folded, Fold.Unfolded -> true
            },
        ) { fold = fold.next(FoldEvent.Tapped) },
    )
}

private enum class Fold {
    /** Four lines hold all of it. */
    Fits,
    Folded,
    Unfolded,
}

private sealed interface FoldEvent {
    data class LaidOut(val cut: Boolean) : FoldEvent
    data object Tapped : FoldEvent
}

private fun Fold.next(event: FoldEvent): Fold = when (event) {
    is FoldEvent.LaidOut -> laidOut(event.cut)
    FoldEvent.Tapped -> tapped()
}

private fun Fold.laidOut(cut: Boolean): Fold = when (this) {
    Fold.Fits, Fold.Folded -> if (cut) Fold.Folded else Fold.Fits

    // No line limit, so it cannot be cut.
    Fold.Unfolded -> if (cut) invalidTransition(this, FoldEvent.LaidOut(cut)) else Fold.Unfolded
}

private fun Fold.tapped(): Fold = when (this) {
    // Late: a relayout (after a rotation) made it fit before the click was turned off.
    Fold.Fits -> Fold.Fits

    Fold.Folded -> Fold.Unfolded

    Fold.Unfolded -> Fold.Folded
}
