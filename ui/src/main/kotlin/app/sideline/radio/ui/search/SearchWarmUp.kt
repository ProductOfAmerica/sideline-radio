package app.sideline.radio.ui.search

import app.sideline.radio.AppGraph
import app.sideline.radio.FIRST_ROWS
import app.sideline.radio.core.CatalogList
import app.sideline.radio.core.need
import app.sideline.radio.core.restored
import app.sideline.radio.core.todayListed
import app.sideline.radio.lists.directory
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.HERO_LOGO
import app.sideline.radio.ui.components.ROW_LOGO
import app.sideline.radio.warm
import coil3.request.CachePolicy
import kotlinx.coroutines.flow.first
import kotlin.time.Clock

/** Search's rows are shorter than Live's, so more of them fill the first screen. */
private const val SEARCH_FIRST_ROWS = FIRST_ROWS + 4

/**
 * Puts in memory the logos of the rows Search shows before typing (the national shows, the listener's
 * teams, then the rest A to Z), after the launch's. They are the rows' logo files, which Live's rows
 * and the widget share. Then, from this device only, the same logos at the size a team page shows them,
 * so a page opened from one of these rows has its logo at once. Nothing waits on this.
 */
internal suspend fun AppGraph.warmSearch() {
    val mine = favorites.teams.first()
    // The school list in the core's catalog, which the HTTP cache answers on every day but the first.
    // Offline there is none, and Search reports that when it is opened.
    val sources = (core.need(CatalogList.Schools).catalog.schools.load as? Load.Loaded)?.value ?: return
    // With the logos Search finds in today's list (searchState).
    val rows = directory(sources, mine, core.restored().todayListed(Clock.System.now()).orEmpty()).inOrder
    val logos = rows.take(SEARCH_FIRST_ROWS).mapNotNull { it.logoUrl }
    warm(logos, ROW_LOGO, ROW_LOGO, crop = false, network = CachePolicy.ENABLED)
    warm(logos, HERO_LOGO, HERO_LOGO, crop = false, network = CachePolicy.DISABLED)
}
