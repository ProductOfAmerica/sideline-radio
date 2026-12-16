package app.sideline.radio.ui.podcasts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.PodcastEpisode
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.toPodcastEpisode
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.invalidTransition
import app.sideline.radio.ui.components.ArtworkHeroCard
import app.sideline.radio.ui.components.BackHeader
import app.sideline.radio.ui.components.CardShape
import app.sideline.radio.ui.components.EpisodeRow
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LabeledLink
import app.sideline.radio.ui.components.LinkButtons
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.PrimaryDisc
import app.sideline.radio.ui.components.PublishStatusStrip
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.failure
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.panelRows
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.components.wash
import app.sideline.radio.ui.components.washColor
import app.sideline.radio.ui.listen.loadOlder
import app.sideline.radio.ui.theme.Sideline

/** How many lines of the description show while it is folded. */
private const val FOLDED_LINES = 4

/** The artwork card's size, the hero. */
private val HERO_ART = 168.dp

/**
 * One show, spec frame 15, on a wash of the show's color: its artwork card with the title, the school and the
 * disc that plays the newest episode, its links and description, and its episodes, newest first, 50 at a time.
 * [color] (none, no wash) is the one the page was opened with, until the show itself says. [loadedId] is
 * the item the player has loaded, which a tap on an episode, or on the disc for the newest, opens the player for.
 */
@Composable
fun PodcastShowScreen(
    state: Load<ShowPage>,
    color: ArgbColor?,
    loadedId: String?,
    onBack: () -> Unit,
    onPlay: (PodcastShow, PodcastEpisode) -> Unit,
    onLink: (String) -> Unit,
    onOlder: () -> Unit,
    onRetry: () -> Unit,
    onRefresh: suspend () -> Unit,
) {
    val colors = Sideline.colors
    val top = washColor((state as? Load.Loaded)?.value?.show?.color ?: color)
    val washed = top != colors.field
    // Remembered as the compiler remembers a lambda written inline: a new one each composition would redraw the page.
    val readTop = remember(top) { { top } }
    val wash = remember(readTop) { Modifier.wash(top = readTop, field = colors.field) }
    if (washed) PublishStatusStrip(readTop)

    CompositionLocalProvider(LocalMutedInk provides if (washed) colors.mutedOnWash else colors.secondary) {
        Box(Modifier.fillMaxSize()) {
            // Below the status bar, where the shell paints the wash's top color.
            Spacer(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).then(wash))
            PullToRefresh(onRefresh, Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = screenPadding()) {
                    item(key = "header", contentType = "header") { BackHeader(title = null, onBack) }
                    when (state) {
                        Load.Loading -> message(key = "loading", text = "Loading the show")
                        is Load.Failed -> failure(what = "Could not load this show", reason = state.reason, onRetry = onRetry)
                        is Load.Loaded -> show(state.value, state.lastRefresh, top, loadedId, ShowActions(onPlay, onLink, onOlder))
                    }
                }
            }
        }
    }
}

/** What a tap on the show page does: play an episode, open a link, load older episodes. */
private data class ShowActions(val onPlay: (PodcastShow, PodcastEpisode) -> Unit, val onLink: (String) -> Unit, val onOlder: () -> Unit)

private fun LazyListScope.show(page: ShowPage, lastRefresh: LastRefresh, wash: Color, loadedId: String?, actions: ShowActions) {
    val episodes = page.episodes.items.map(ContentItem::toPodcastEpisode)
    // What a tap on the newest episode's row does, so the disc is offered when that row plays.
    val newest = episodes.firstOrNull()?.takeIf { it.streamUrl != null }
    item(key = "hero", contentType = "hero") { ShowHero(page.show, newest, wash, loadedId, onPlay = { episode -> actions.onPlay(page.show, episode) }) }
    val links = listOfNotNull(page.show.appleLink?.let { url -> LabeledLink(label = "Apple Podcasts", url = url) }, page.show.spotifyLink?.let { url -> LabeledLink(label = "Spotify", url = url) })
    if (links.isNotEmpty() || page.description != null) item(key = "about", contentType = "show-panel") { About(links, page.description, actions.onLink) }
    refreshNotice(lastRefresh)
    item(key = "label", contentType = "label") { SectionLabel(if (episodes.isEmpty()) "No episodes right now" else "Latest episodes") }
    if (episodes.isEmpty()) return
    panelRows(episodes, key = PodcastEpisode::id, contentType = { "episode-row" }) { episode -> EpisodeRow(episode, page.show, onPlay = { actions.onPlay(page.show, episode) }, today = page.today) }
    loadOlder(page.episodes.older, page.episodes.refreshing, "Could not load older episodes", actions.onOlder)
}

/** The show's artwork card, its title, school and number of episodes, and the disc that plays [newest] ([onPlay]), or opens the player when [loadedId] is it. */
@Composable
private fun ShowHero(show: PodcastShow, newest: PodcastEpisode?, wash: Color, loadedId: String?, onPlay: (PodcastEpisode) -> Unit) {
    val colors = Sideline.colors
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).height(IntrinsicSize.Min)) {
        ArtworkHeroCard(show.artworkUrl, isLive = false, fullBleed = true, heroSize = HERO_ART, wash = wash)
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                BasicText(
                    show.title.orEmpty(),
                    style = Sideline.type.heading.copy(color = colors.ink),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                listOfNotNull(show.school, show.episodeCount?.let(::episodes)).takeIf { it.isNotEmpty() }?.let {
                    BasicText(it.joinToString(" · "), style = Sideline.type.small.copy(color = LocalMutedInk.current), modifier = Modifier.padding(top = 4.dp))
                }
            }
            newest?.let { episode ->
                val label = if (episode.id == loadedId) "Open the player for the newest episode" else "Play the newest episode"
                PrimaryDisc(Icons.Play, label, onClick = { onPlay(episode) })
            }
        }
    }
}

/** The show's Apple Podcasts and Spotify pages where it has them, and its description, on a card. */
@Composable
private fun About(links: List<LabeledLink>, description: String?, onLink: (String) -> Unit) {
    Column(
        Modifier
            .padding(start = 12.dp, end = 12.dp, top = 16.dp)
            .fillMaxWidth()
            .clip(CardShape)
            .background(Sideline.colors.panel)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (links.isNotEmpty()) LinkButtons(links, onLink)
        description?.let { Description(it) }
    }
}

/** "211 episodes", as the API counts them. */
private fun episodes(count: Int): String = if (count == 1) "1 episode" else "$count episodes"

/** [FOLDED_LINES] lines; a tap on a longer text shows all of it, a second tap folds it again. */
@Composable
private fun Description(text: String) {
    var fold by rememberSaveable { mutableStateOf(Fold.Fits) }
    BasicText(
        text,
        style = Sideline.type.small.copy(color = Sideline.colors.secondary),
        maxLines = when (fold) {
            Fold.Fits, Fold.Folded -> FOLDED_LINES
            Fold.Unfolded -> Int.MAX_VALUE
        },
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { fold = fold.next(FoldEvent.LaidOut(cut = it.hasVisualOverflow)) },
        modifier = Modifier.clickable(
            interactionSource = null,
            indication = null,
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
