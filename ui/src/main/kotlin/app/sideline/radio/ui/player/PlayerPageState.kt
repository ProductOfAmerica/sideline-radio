package app.sideline.radio.ui.player

import app.sideline.radio.data.Matchup
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.School
import app.sideline.radio.data.Side
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.next
import kotlin.time.Instant

/** The loaded item as its own API record describes it: what [app.sideline.radio.core.NowPlaying] does not carry. */
sealed interface PlayerDetails {
    /** A live broadcast or a replay, as the rows have it: two teams, or a show with no opponent. */
    data class Broadcast(val row: Matchup) : PlayerDetails

    /**
     * A podcast episode published at [publishedAt], dated from [today], the day it was fetched. [show] is null when the API
     * names no show for it, [school] when it names no school.
     */
    data class Episode(val publishedAt: Instant, val show: ShowLookup?, val today: ListenerDay, val school: School?) : PlayerDetails
}

/** The episode's show [uid], looked up after the episode's own record. Only the row that opens the show waits on it. */
data class ShowLookup(val uid: String, val show: Load<PodcastShow>)

sealed interface PlayerPageState {
    /** Fetching the loaded item. The page shows what the player itself knows. */
    data object Loading : PlayerPageState

    /**
     * [details] describe [mediaId], and stay while another crew of its game plays. [crewOrder] is the
     * crew switch's options ([crewOrder] the function), empty when none is linked.
     */
    data class Loaded(val mediaId: String, val details: PlayerDetails, val crewOrder: List<String>) : PlayerPageState

    /** The API has no such item (a test stream) or could not be reached. The page shows what the player knows. */
    data object Failed : PlayerPageState
}

sealed interface PlayerPageEvent {
    /** Another item started playing. */
    data class ItemChanged(val mediaId: String) : PlayerPageEvent
    data class Fetched(val mediaId: String, val details: PlayerDetails) : PlayerPageEvent
    data object FetchFailed : PlayerPageEvent

    /** The episode's show was looked up. */
    data class ShowLookedUp(val event: LoadEvent<PodcastShow>) : PlayerPageEvent
}

/**
 * Every change to the page state goes through here. Any other pair is a bug in [PlayerViewModel]:
 * a newer item cancels the work for the old one before it can send anything.
 */
internal fun PlayerPageState.on(event: PlayerPageEvent): PlayerPageState = when (event) {
    is PlayerPageEvent.ItemChanged -> afterItemChanged(event)
    is PlayerPageEvent.Fetched -> afterFetched(event)
    PlayerPageEvent.FetchFailed -> afterFetchFailed(event)
    is PlayerPageEvent.ShowLookedUp -> afterShowLookedUp(event)
}

/** The show to look up again: the episode's on screen, when its lookup failed. Null otherwise, as after a tap on a page that has moved on. */
internal fun PlayerPageState.failedShow(): String? = when (this) {
    is PlayerPageState.Loaded -> when (details) {
        is PlayerDetails.Episode -> details.show?.takeIf { it.show is Load.Failed }?.uid
        is PlayerDetails.Broadcast -> null
    }

    PlayerPageState.Loading, PlayerPageState.Failed -> null
}

/** What the page draws while the player has [mediaId] loaded: the record on screen, while it is that item's or another crew's of its game. */
internal fun PlayerPageState.shownFor(mediaId: String?): PlayerPageState.Loaded? = when (this) {
    is PlayerPageState.Loaded -> takeIf { it.mediaId == mediaId || mediaId in crewOrder }
    PlayerPageState.Loading, PlayerPageState.Failed -> null
}

/**
 * The record while it describes [mediaId], with the logos [named] has for its teams; until it does, or when it cannot,
 * [picked].
 */
internal fun PlayerPageState.orPicked(mediaId: String?, picked: PlayerPageState.Loaded?, named: List<Side>): PlayerPageState = shownFor(mediaId)?.withLogos(named) ?: picked?.takeIf { it.shownFor(mediaId) != null } ?: this

// A record fetched by itself finds a logo only in itself: one found in a list, as the mini player draws it, stays.
private fun PlayerPageState.Loaded.withLogos(named: List<Side>): PlayerPageState.Loaded = when (details) {
    is PlayerDetails.Broadcast -> copy(details = PlayerDetails.Broadcast(details.row.copy(home = details.row.home.withLogo(named), away = details.row.away?.withLogo(named))))
    is PlayerDetails.Episode -> this
}

private fun Side.withLogo(named: List<Side>): Side {
    val logo = named.firstOrNull { it.name == name && it.name != null }?.logoUrl ?: return this
    return copy(logoUrl = logo)
}

// Another crew of the game on screen changes nothing but the switch's selection, which follows the
// player. Its own record would swap the teams' sides and reword the details (each school's record has
// its own location, channel and links: Oklahoma's and Michigan's in content-live-linked.json).
private fun PlayerPageState.afterItemChanged(event: PlayerPageEvent.ItemChanged): PlayerPageState = when (this) {
    is PlayerPageState.Loaded -> if (event.mediaId in crewOrder) this else PlayerPageState.Loading
    PlayerPageState.Loading, PlayerPageState.Failed -> PlayerPageState.Loading
}

private fun PlayerPageState.afterFetched(event: PlayerPageEvent.Fetched): PlayerPageState = when (this) {
    PlayerPageState.Loading -> loaded(event)
    is PlayerPageState.Loaded, PlayerPageState.Failed -> invalid(event)
}

private fun PlayerPageState.afterFetchFailed(event: PlayerPageEvent): PlayerPageState = when (this) {
    PlayerPageState.Loading -> PlayerPageState.Failed
    is PlayerPageState.Loaded, PlayerPageState.Failed -> invalid(event)
}

private fun PlayerPageState.afterShowLookedUp(event: PlayerPageEvent.ShowLookedUp): PlayerPageState = when (this) {
    is PlayerPageState.Loaded -> withShow(event)
    PlayerPageState.Loading, PlayerPageState.Failed -> invalid(event)
}

private fun loaded(event: PlayerPageEvent.Fetched): PlayerPageState.Loaded {
    val order = when (val details = event.details) {
        is PlayerDetails.Broadcast -> crewOrder(details.row)
        is PlayerDetails.Episode -> emptyList()
    }
    return PlayerPageState.Loaded(event.mediaId, event.details, order)
}

private fun PlayerPageState.Loaded.withShow(event: PlayerPageEvent.ShowLookedUp): PlayerPageState = when (details) {
    is PlayerDetails.Episode -> details.show?.let { lookup ->
        copy(details = details.copy(show = lookup.copy(show = lookup.show.next(event.event))))
    } ?: invalid(event)

    is PlayerDetails.Broadcast -> invalid(event)
}

private fun PlayerPageState.invalid(event: PlayerPageEvent): Nothing = error("Player page: $event is not valid in $this")
