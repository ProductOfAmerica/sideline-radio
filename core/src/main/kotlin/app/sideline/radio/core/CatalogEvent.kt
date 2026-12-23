package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.api.Source
import app.sideline.radio.rules.LoadEvent

/** What changes the [Catalog]. */
sealed interface CatalogEvent : CoreEvent {
    /** A surface shows [list]: it is asked for unless what the catalog holds is fresh ([isFresh]) or a request is under way. */
    data class Needed(val list: CatalogList) : CatalogEvent

    /** A pull to refresh of [list]: the server is asked again, whatever the catalog holds. */
    data class Refresh(val list: CatalogList) : CatalogEvent

    /** The device has a network for apps again. Counted ([Catalog.returns]), for the lists that could not load without one. */
    data object NetworkReturned : CatalogEvent

    /** Request [request] for today's list answered or failed: [result] is [LoadEvent.Arrived] or [LoadEvent.LoadFailed]. */
    data class TodayFetched(val request: Long, val result: LoadEvent<List<ContentItem>>) : CatalogEvent

    /** As [TodayFetched], for the week. */
    data class WeekFetched(val request: Long, val result: LoadEvent<Scheduled>) : CatalogEvent

    /** As [TodayFetched], for the school list. */
    data class SchoolsFetched(val request: Long, val result: LoadEvent<List<Source>>) : CatalogEvent

    /** As [TodayFetched], for the starred teams' week. */
    data class StarredFetched(val request: Long, val result: LoadEvent<StarredWeek>) : CatalogEvent
}
