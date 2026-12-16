package app.sideline.radio.ui.search

import android.content.Context
import app.sideline.radio.FIRST_ROWS
import app.sideline.radio.core.CatalogList
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.need
import app.sideline.radio.core.restored
import app.sideline.radio.core.todayListed
import app.sideline.radio.lists.directory
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.HERO_LOGO
import app.sideline.radio.ui.components.ROW_LOGO
import app.sideline.radio.warm
import coil3.request.CachePolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Search's rows are shorter than Live's, so more of them fill the first screen. */
private const val SEARCH_FIRST_ROWS = FIRST_ROWS + 4

/**
 * Puts in memory the logos of the rows Search shows before typing (the national shows, the listener's
 * teams, then the rest A to Z), after the launch's. They are the rows' logo files, which Live's rows
 * and the widget share. Then, from this device only, the same logos at the size a team page shows them,
 * so a page opened from one of these rows has its logo at once. The listener's teams are read once from
 * [starred], the lists from the [core] at the [clock]'s time; the images load through [context]. Nothing
 * waits on this.
 */
internal suspend fun warmSearch(starred: Flow<Set<String>>, core: Core, clock: Clock, context: Context) {
    val mine = starred.first()
    // The school list in the core's catalog, which the HTTP cache answers on every day but the first.
    // Offline there is none, and Search reports that when it is opened.
    val sources = (core.need(CatalogList.Schools).catalog.schools.load as? Load.Loaded)?.value ?: return
    // With the logos Search finds in today's list (searchState).
    val rows = directory(sources, mine, core.restored().todayListed(clock.now()).orEmpty()).inOrder
    val logos = rows.take(SEARCH_FIRST_ROWS).mapNotNull { it.logoUrl }
    context.warm(logos, ROW_LOGO, ROW_LOGO, crop = false, network = CachePolicy.ENABLED)
    context.warm(logos, HERO_LOGO, HERO_LOGO, crop = false, network = CachePolicy.DISABLED)
}
