package app.sideline.radio.ui.listen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.PlayEvent
import app.sideline.radio.core.PlayFrom
import app.sideline.radio.core.picked
import app.sideline.radio.core.play
import app.sideline.radio.data.InProgress
import app.sideline.radio.data.Listened
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.ListeningHistory
import app.sideline.radio.data.Reset
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.item
import app.sideline.radio.data.facts
import app.sideline.radio.data.inProgress
import app.sideline.radio.data.playableAt
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.toPodcastEpisode
import app.sideline.radio.rules.Playable
import app.sideline.radio.ui.components.CardShape
import app.sideline.radio.ui.components.ResetNotice
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Continue listening, as the spec's frame 4 draws it, restyled: the three replays and episodes left unfinished
 * on this device that were played last, the most recently played first, each with how much is left
 * ([inProgress]). The first is the resume card, on a tint of its color with a disc that resumes it; the others are rows
 * under it. A first tap on any fetches the item again (its stream address expires) and plays it where
 * the listener stopped; a tap on the item already loaded ([loadedId]) opens the player ([onOpen]). Draws nothing when nothing
 * is unfinished.
 *
 * One item of Listen's list; [ContinueListeningViewModel] makes [card].
 */
@Composable
fun ContinueListening(card: ContinueCard, loadedId: String?, onOpen: (Listened) -> Unit, onDismissReset: () -> Unit) {
    when (card) {
        ContinueCard.Reading -> Unit
        is ContinueCard.Read -> ReadCard(card, loadedId, onOpen, onDismissReset)
    }
}

/** The color Listen is washed in: the newest unfinished item's, none when there is none or it was kept before colors were. */
internal fun ContinueCard.resumeColor(): ArgbColor? = when (this) {
    ContinueCard.Reading -> null
    is ContinueCard.Read -> rows.firstOrNull()?.entry?.item?.color
}

/** What the card shows. */
sealed interface ContinueCard {
    /** The history is being read from the device. Nothing is drawn meanwhile. */
    data object Reading : ContinueCard

    /** [rows] are the unfinished entries listed. [reset] says whether the history was cleared as unreadable; [opening], what a tap is doing. */
    data class Read(val rows: List<InProgress>, val reset: Reset, val opening: Opening) : ContinueCard
}

/** A tap on a row: its item fetched again by id, then played. */
sealed interface Opening {
    data object Idle : Opening

    data class Fetching(val id: String) : Opening

    /** Said on the row [id], whose entry stays. A tap tries again. */
    data class Failed(val id: String, val failure: OpenFailure) : Opening
}

/** Why opening an item failed. */
enum class OpenFailure {
    /** The API could not be reached, or did not answer for the item. */
    Unloadable,

    /** The API answered with no stream for it. */
    NothingToPlay,
}

sealed interface OpeningEvent {
    data class Tapped(val id: String) : OpeningEvent

    data class Played(val id: String) : OpeningEvent

    data class FetchFailed(val id: String, val failure: OpenFailure) : OpeningEvent

    /**
     * A newer play intent than the last tap's, or audio the app started after it: another item, a
     * resume, Try again, Jump to live, or a newer tap that fetches first. A row still being fetched yields.
     */
    data object Cancelled : OpeningEvent
}

/** Every change to [Opening]. A newer tap cancels the older one's fetch before it can answer, so an answer is always the tapped row's. */
internal fun Opening.after(event: OpeningEvent): Opening = when (this) {
    is Opening.Fetching -> after(event)

    Opening.Idle, is Opening.Failed -> when (event) {
        is OpeningEvent.Tapped -> Opening.Fetching(event.id)
        is OpeningEvent.Played, is OpeningEvent.FetchFailed -> invalid(event)
        OpeningEvent.Cancelled -> this
    }
}

class ContinueListeningViewModel(
    private val history: ListeningHistory,
    private val api: ContentApi,
    private val core: Core,
    /** What a replay resumed is played as of. */
    private val clock: Clock,
) : ViewModel() {

    private val opening = MutableStateFlow<Opening>(Opening.Idle)

    // Follows each write the playback service makes, every 15 seconds while an item plays.
    val state: StateFlow<ContinueCard> =
        combine(history.entries, history.reset, opening) { entries, reset, opening -> ContinueCard.Read(inProgress(entries), reset, opening) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), ContinueCard.Reading)

    private var fetch: Job? = null

    /** The sequence of the last tap's play intent. Its fetch is stopped once the core has a newer one. */
    private var asked: Long = 0L

    init {
        viewModelScope.launch {
            core.state.map { state -> state.intents.latest }.distinctUntilChanged().collect { latest ->
                if (latest > asked) {
                    fetch?.cancel()
                    send(OpeningEvent.Cancelled)
                }
            }
        }
    }

    /**
     * Plays [entry]'s item, fetched again by id, as a play intent from the app: the core hands it on unless a newer
     * intent came first. Where it starts is the session's rule (the listening history's resumeAt).
     */
    fun open(entry: Listened) {
        fetch?.cancel()
        val sequence = core.play(PlayFrom.App)
        asked = sequence
        send(OpeningEvent.Tapped(entry.id))
        fetch = viewModelScope.launch {
            val playable = try {
                playable(entry)
            } catch (_: IOException) {
                // A fetch cancelled while its answer was read or decoded still lands here when that step fails.
                ensureActive()
                core.post(PlayEvent.Resolved(sequence, picked = null))
                send(OpeningEvent.FetchFailed(entry.id, OpenFailure.Unloadable))
                return@launch
            }
            core.post(PlayEvent.Resolved(sequence, playable?.picked()))
            send(if (playable == null) OpeningEvent.FetchFailed(entry.id, OpenFailure.NothingToPlay) else OpeningEvent.Played(entry.id))
        }
    }

    fun acknowledgeReset() {
        viewModelScope.launch { history.acknowledgeReset() }
    }

    /** As a list would play it, from its record fetched now: a replay as its row, an episode under the show kept with it. */
    private suspend fun playable(entry: Listened): Playable? {
        val record = api.item(entry.id)
        return when (val item = entry.item) {
            is ListenedItem.Replay -> replayPlayable(record, item)
            is ListenedItem.Episode -> episodePlayable(record, item)
        }
    }

    private fun replayPlayable(record: ContentItem, item: ListenedItem.Replay): Playable? {
        val now = clock.now()
        val row = present(record.facts(), now, clock.zone(), Board(), scoresOn = true)
        // The logo kept with the entry may have been found in the list it was first played from
        // (schoolLogo), which this record alone does not hold: kept, or the card would lose it once resumed.
        return row.copy(home = row.home.copy(logoUrl = row.home.logoUrl ?: item.home.logoUrl)).playableAt(now)
    }

    private fun episodePlayable(record: ContentItem, item: ListenedItem.Episode): Playable? {
        val episode = record.toPodcastEpisode()
        val url = episode.streamUrl ?: return null
        return Playable(
            id = episode.id,
            streamUrl = url,
            title = episode.title,
            subtitle = item.show,
            artworkUrl = episode.artworkUrl,
            isLive = false,
            description = ListenedItem.Episode(title = episode.title, show = item.show, artworkUrl = episode.artworkUrl, color = episode.color),
            color = episode.color,
        )
    }

    private fun send(event: OpeningEvent) = opening.update { it.after(event) }
}

private fun Opening.invalid(event: OpeningEvent): Nothing = error("Continue listening: $event is not valid in $this")

@Composable
private fun ReadCard(card: ContinueCard.Read, loadedId: String?, onOpen: (Listened) -> Unit, onDismissReset: () -> Unit) {
    Column {
        ResetBanner(card.reset, onDismissReset)
        val first = card.rows.firstOrNull() ?: return@Column
        SectionLabel("Continue listening")
        ResumeCard(first, card.opening, loadedId, onOpen = { onOpen(first.entry) })
        ContinueRowsPanel(card.rows.drop(1), card.opening, onOpen)
    }
}

@Composable
private fun ResetBanner(reset: Reset, onDismiss: () -> Unit) {
    when (reset) {
        Reset.None -> Unit
        Reset.Unacknowledged -> ResetNotice("Your listening history could not be read and was cleared.", onDismiss)
    }
}

/** The rows under the resume card, in one panel, inside the single item of Listen's list. */
@Composable
private fun ContinueRowsPanel(rows: List<InProgress>, opening: Opening, onOpen: (Listened) -> Unit) {
    if (rows.isEmpty()) return
    // One panel, as panelRows draws one.
    Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp).clip(CardShape).background(Sideline.colors.panel)) {
        rows.forEachIndexed { index, row ->
            key(row.entry.id) {
                if (index > 0) Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(1.dp).background(Sideline.colors.hairline))
                ContinueRow(row, opening, onOpen = { onOpen(row.entry) })
            }
        }
    }
}

private fun Opening.Fetching.after(event: OpeningEvent): Opening = when (event) {
    is OpeningEvent.Tapped -> Opening.Fetching(event.id)
    is OpeningEvent.Played -> if (id == event.id) Opening.Idle else invalid(event)
    is OpeningEvent.FetchFailed -> if (id == event.id) Opening.Failed(id, event.failure) else invalid(event)
    OpeningEvent.Cancelled -> Opening.Idle
}
