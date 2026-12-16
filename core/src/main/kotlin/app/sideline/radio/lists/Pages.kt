package app.sideline.radio.lists

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.nextPageBefore
import app.sideline.radio.data.api.plusPage
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.invalidTransition
import app.sideline.radio.rules.map
import app.sideline.radio.rules.next

// A newest-first list loaded a page at a time, by Load older: Listen's replays and a show page's episodes.

/**
 * The pages loaded so far, as one list in the API's order with no item twice, where the next older page
 * stands, and whether the first page is currently refreshing over what is held.
 */
data class Paged(val items: List<ContentItem>, val older: Older, val refreshing: Boolean = false) {
    /** Load older can start only when a next page is open to ask and no first-page refresh is under way. */
    val canLoadOlder: Boolean
        get() = !refreshing && (older == Older.Available || older is Older.Failed)
}

sealed interface Older {
    /** Load older is offered. */
    data object Available : Older

    data object Loading : Older

    /** The last ask failed; it can be made again. */
    data class Failed(val reason: String) : Older

    /** The list is whole: a page added nothing to it. */
    data object Ended : Older
}

sealed interface OlderEvent {
    data object Asked : OlderEvent
    data class Arrived(val page: List<ContentItem>) : OlderEvent
    data class LoadFailed(val reason: String) : OlderEvent

    /**
     * The list is being asked for again from its first page: a page under way is dropped, and new
     * [Asked] requests are held off until [Refreshed] or [RefreshFailed] finishes the refresh.
     */
    data object RefreshStarted : OlderEvent

    /** The first-page refresh failed; the rows held stay and Load older is unlocked again. */
    data object RefreshFailed : OlderEvent

    /** That first page arrived, for a pull to refresh: see [refreshedBy]. */
    data class Refreshed(val page: List<ContentItem>) : OlderEvent
}

/** A list's first page. One that is empty has nothing older. */
fun firstPage(items: List<ContentItem>): Paged = Paged(items, if (items.isEmpty()) Older.Ended else Older.Available)

fun Paged.next(event: OlderEvent): Paged = when (event) {
    OlderEvent.RefreshStarted -> copy(
        older = if (older == Older.Loading) Older.Available else older,
        refreshing = true,
    )

    OlderEvent.RefreshFailed -> if (refreshing) copy(refreshing = false) else invalidTransition(this, event)

    OlderEvent.Asked -> asked()

    is OlderEvent.Arrived -> arrived(event)

    is OlderEvent.LoadFailed -> when (older) {
        Older.Loading -> copy(older = Older.Failed(event.reason))
        Older.Available, is Older.Failed, Older.Ended -> invalidTransition(older, event)
    }

    is OlderEvent.Refreshed -> refreshed(event)
}

/**
 * The list once its first page [page] arrives over what is held: merged into a list held, by a pull to
 * refresh ([OlderEvent.Refreshed]); with none (its first load, or a retry after that failed), the list from [page].
 */
fun Load<Paged>.withFirstPage(page: List<ContentItem>): Paged = when (this) {
    is Load.Loaded -> value.next(OlderEvent.Refreshed(page))
    Load.Loading, is Load.Failed -> firstPage(page)
}

/** Marks a loaded [Paged] list as refreshing its first page, dropping any older-page request under way. */
fun Load<Paged>.startingFirstPage(): Load<Paged> = map { it.next(OlderEvent.RefreshStarted) }

/** Applies a first-page [result] to [this], clearing [Paged.refreshing] even when the refresh failed. */
fun Load<Paged>.afterFirstPage(result: LoadEvent<List<ContentItem>>): Load<Paged> {
    val settled = when (result) {
        is LoadEvent.LoadFailed -> map { if (it.refreshing) it.next(OlderEvent.RefreshFailed) else it }
        is LoadEvent.Arrived, is LoadEvent.Saved -> this
    }
    return settled.next(result.map(settled::withFirstPage))
}

private fun Paged.asked(): Paged = if (refreshing) {
    this
} else {
    when (older) {
        Older.Available, is Older.Failed -> copy(older = Older.Loading)

        // A second tap on Load older before the first is answered, or one that reached Load older as it went.
        Older.Loading, Older.Ended -> this
    }
}

private fun Paged.arrived(event: OlderEvent.Arrived): Paged = when (older) {
    Older.Loading -> {
        // The API repeats items at a page's boundary (see plusPage), so even the last page is not
        // empty: the one that adds nothing ends the list.
        val merged = items.plusPage(event.page)
        Paged(merged, if (merged.size == items.size) Older.Ended else Older.Available, refreshing = refreshing)
    }

    Older.Available, is Older.Failed, Older.Ended -> invalidTransition(older, event)
}

private fun Paged.refreshed(event: OlderEvent.Refreshed): Paged = when (older) {
    // A failed ask is not kept: a refresh that answered offers Load older again.
    Older.Available, is Older.Failed -> refreshedBy(event.page, reachedOlder = Older.Available)

    // Whole, unless the fresh page does not reach the rows held.
    Older.Ended -> refreshedBy(event.page, reachedOlder = Older.Ended)

    // A refresh drops the page under way before it asks.
    Older.Loading -> invalidTransition(older, event)
}

/**
 * The list once a pull to refresh brought [page], its first page, again.
 *
 * When [page] reaches the rows held (its oldest is no newer than the newest held), the list is [page]
 * followed by the held rows below it: new rows first, a row in both as [page] has it, the older pages
 * kept, and [reachedOlder] for the next older page, still asked for before the oldest row held. A held
 * row within [page]'s stretch that [page] no longer lists goes, so the order stays newest first.
 *
 * When it does not, a page or more arrived since, and the stretch between [page]'s oldest row and the
 * newest held may hold rows never loaded. Load older asks only before the oldest row shown, so with the
 * held rows under [page] nothing could ever load that stretch: the list starts again from [page], as a
 * first load does, and Load older brings the stretch and then the rows that were held. So does an empty
 * [page]: the server lists nothing.
 */
private fun Paged.refreshedBy(page: List<ContentItem>, reachedOlder: Older): Paged {
    val oldestFresh = page.nextPageBefore() ?: return firstPage(page)
    val newestHeld = items.maxOfOrNull { it.publishDate } ?: return firstPage(page)
    if (oldestFresh > newestHeld) return firstPage(page)
    val fresh = page.mapTo(HashSet()) { it.contentUid }
    return Paged(page + items.filter { it.publishDate <= oldestFresh && it.contentUid !in fresh }, reachedOlder)
}
