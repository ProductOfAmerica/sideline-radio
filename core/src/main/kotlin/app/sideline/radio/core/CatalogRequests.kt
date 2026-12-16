package app.sideline.radio.core

import kotlinx.coroutines.flow.first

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

/** The catalog once the copy of today's list kept on this device has been read in: for a surface that reads it without asking. */
suspend fun Core.restored(): Catalog = state.first { current -> current.catalog.restored }.catalog
