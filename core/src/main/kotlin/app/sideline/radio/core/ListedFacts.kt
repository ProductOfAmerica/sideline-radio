package app.sideline.radio.core

import app.sideline.radio.data.BroadcastFacts
import app.sideline.radio.data.StatusFacts
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.facts
import app.sideline.radio.rules.map

// Where the lists the core holds have a broadcast, for its status and for the facts a tap picks it with.

/**
 * The facts of the broadcast [id] as a list the core holds has it, the catalog's or a surface's own, a crew's with its
 * own status. Null when none lists it.
 */
internal fun CoreState.listedFacts(id: String): BroadcastFacts? = contentLists().held(id)?.let { held -> held.row.copy(statusFacts = held.statusFacts) }

/** The facts of the row that holds a broadcast, and [crew], its id, when it is one of the row's crews rather than the row's own. */
internal class Held(val row: BroadcastFacts, val crew: String?) {
    /** What the broadcast's own status is read from. */
    val statusFacts: StatusFacts get() = crew?.let { id -> row.crews.single { listed -> listed.id == id }.statusFacts } ?: row.statusFacts
}

/** Where the catalog holds the broadcast [id], in today's list or the week's. Null when it holds none. */
internal fun Catalog.held(id: String): Held? = listOf(ContentList(today.load.listed()), ContentList(week.load.map(Scheduled::items).listed())).held(id)

/** The [items] of one list the core holds, and the [logos] its rows find a school's logo in. */
private class ContentList(val items: List<ContentItem>, val logos: List<ContentItem> = items) {
    fun item(id: String): Held? = items.firstOrNull { item -> item.contentUid == id }?.let { item -> Held(item.facts(held = logos), crew = null) }

    fun crew(id: String): Held? = items.asSequence()
        .filter { item -> item.alternates.any { alternate -> alternate.contentUid == id } }
        .map { item -> item.facts(held = logos) }
        .firstOrNull { facts -> facts.crews.any { crew -> crew.id == id } }
        ?.let { facts -> Held(facts, crew = id) }
}

/** Where these lists hold the broadcast [id]: as an item of one, or failing that as a crew of one of theirs. Null when none does. */
private fun List<ContentList>.held(id: String): Held? = firstNotNullOfOrNull { list -> list.item(id) } ?: firstNotNullOfOrNull { list -> list.crew(id) }

/** Every list a broadcast can have been tapped in: the catalog's, then what each surface holds itself or found. */
private fun CoreState.contentLists(): List<ContentList> {
    val today = catalog.today.load.listed()
    val week = catalog.week.load.map(Scheduled::items).listed()
    val starred = catalog.starred.load.map(StarredWeek::items).listed()
    val surfaces = listed.values.mapNotNull { surface ->
        when (surface) {
            is Listed.Own -> ContentList(surface.items)

            // Today's list lends a search's rows their logos, as it does on screen.
            is Listed.Found -> ContentList(surface.items, logos = surface.items + today)

            // Each shows the catalog's lists, and a followed game's card plays nothing.
            is Listed.Widget, is Listed.Cards, Listed.Today, is Listed.Live -> null
        }
    }
    return listOf(ContentList(today), ContentList(week), ContentList(starred)) + surfaces
}
