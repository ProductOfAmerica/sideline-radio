package app.sideline.radio.core

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.datetime.toLocalDateTime

// How a surface asks the core for a list of its catalog and waits for it.

/** Posts a need of [list], and returns the state once it is met: no request for it under way or waiting for a host. */
suspend fun Core.need(list: CatalogList): CoreState {
    after(CatalogEvent.Needed(list))
    return state.first { current -> current.catalog[list].asking.let { asking -> !asking.underWay && !asking.waiting } }
}

/** Asks the server again for [list], as a pull to refresh does, and returns the state once that is answered or has failed. */
suspend fun Core.refresh(list: CatalogList): CoreState {
    val asked = after(CatalogEvent.Refresh(list)).catalog[list].asking.asked
    return state.first { current -> current.catalog[list].asking.hasSettled(asked) }
}

/**
 * Needs each of [lists] now and again each time the date changes in the core's zone, for as long as a surface that shows
 * them is on screen. A fresh list asks nothing ([isFresh]). Returns only when cancelled.
 */
suspend fun Core.needAsDaysPass(lists: () -> List<CatalogList>) {
    state.map { current -> current.now.toLocalDateTime(current.zone).date }.distinctUntilChanged().collect {
        lists().forEach { list -> post(CatalogEvent.Needed(list)) }
    }
}

/** The catalog once the copy of today's list kept on this device has been read in: for a surface that reads it without asking. */
suspend fun Core.restored(): Catalog = state.first { current -> current.catalog.restored }.catalog
