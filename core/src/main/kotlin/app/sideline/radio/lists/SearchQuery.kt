package app.sideline.radio.lists

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.invalidTransition
import app.sideline.radio.rules.next
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

// When Search asks the service. Schools are matched on the phone on every keystroke; games, replays
// and episodes are two requests, made only for a query that has settled: [MIN_QUERY] characters or
// more, then a pause in typing of [SEARCH_PAUSE] or the keyboard's search key. A newer query cancels
// the requests of the one before, and the query already asked is never asked again.

/** Shorter than this, only schools are matched: the service is not asked for the first letters of a word. */
internal const val MIN_QUERY = 3

/** How long typing must pause before the query is asked. */
internal val SEARCH_PAUSE: Duration = 500.milliseconds

/**
 * What [text] asks the service for: trimmed and in lower case, as the service ignores case (measured 2026-12-06),
 * so "Louisville" and "louisville" are one query. Null when it is shorter than [MIN_QUERY].
 */
fun searchTerm(text: String): String? = text.trim().lowercase().takeIf { it.length >= MIN_QUERY }

/** What made the field's query worth looking at again. */
enum class Trigger { Typing, SearchKey }

sealed interface Asking {
    /** No request: too short, or already asked. */
    data object No : Asking

    /** [term] is asked for once [pause] has gone by with nothing typed. */
    data class After(val term: String, val pause: Duration) : Asking
}

/**
 * Whether and when [term] (see [searchTerm]) is asked for, with [searched] what was asked last. The
 * query already asked is not asked again, loaded, under way or failed: a failed group has its own Try again.
 */
fun whenAsked(term: String?, searched: Searched, trigger: Trigger): Asking {
    val alreadyAsked = when (searched) {
        Searched.None -> false
        is Searched.For -> searched.term == term
    }
    if (term == null || alreadyAsked) return Asking.No
    return Asking.After(
        term,
        when (trigger) {
            Trigger.Typing -> SEARCH_PAUSE
            Trigger.SearchKey -> Duration.ZERO
        },
    )
}

/**
 * The last query asked of the service, and its two answers as far as they have come. The broadcasts are
 * kept as the server sent them: their rows are made when shown, so a row's status follows the clock.
 */
sealed interface Searched {
    data object None : Searched

    data class For(val term: String, val broadcasts: Load<List<ContentItem>>, val episodes: Load<List<LatestEpisode>>) : Searched
}

sealed interface SearchEvent {
    /** [term], another than the last, is asked for. */
    data class Asked(val term: String) : SearchEvent

    data class BroadcastsLoaded(val term: String, val event: LoadEvent<List<ContentItem>>) : SearchEvent

    data class EpisodesLoaded(val term: String, val event: LoadEvent<List<LatestEpisode>>) : SearchEvent
}

/** The only place [Searched] changes. An answer comes only for the query asked last: an older one's requests are cancelled. */
fun Searched.next(event: SearchEvent): Searched = when (this) {
    is Searched.None -> after(event)
    is Searched.For -> after(event)
}

private fun Searched.None.after(event: SearchEvent): Searched = when (event) {
    is SearchEvent.Asked -> Searched.For(event.term, Load.Loading, Load.Loading)
    is SearchEvent.BroadcastsLoaded, is SearchEvent.EpisodesLoaded -> invalidTransition(this, event)
}

private fun Searched.For.after(event: SearchEvent): Searched = when (event) {
    is SearchEvent.Asked -> if (event.term != term) Searched.For(event.term, Load.Loading, Load.Loading) else invalidTransition(this, event)
    is SearchEvent.BroadcastsLoaded -> if (event.term == term) copy(broadcasts = broadcasts.next(event.event)) else invalidTransition(this, event)
    is SearchEvent.EpisodesLoaded -> if (event.term == term) copy(episodes = episodes.next(event.event)) else invalidTransition(this, event)
}
