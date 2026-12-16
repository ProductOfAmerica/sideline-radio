package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.api.Source
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/**
 * The content API's lists that the [Catalog] holds, as [CatalogFetches] asks for them, each in a coroutine of the
 * core's scope: any number may run at once, one for each list, and a newer request for a list cancels the one under
 * way, so each call stops at its next suspension when cancelled. Each throws an IOException when it fails, which the
 * list shows as its failure; another exception is a bug, and is not caught.
 */
interface ContentSource {
    /** This source with each request checked with the server, for a pull to refresh. */
    val revalidating: ContentSource

    /** Live and scheduled audio from 12 hours before [now] to the end of its day in [zone], unfiltered. */
    suspend fun today(now: Instant, zone: TimeZone): List<ContentItem>

    /** The seven days after [now]'s day in [zone], whole, or cut and said so. */
    suspend fun week(now: Instant, zone: TimeZone): Scheduled

    /** Every school and network that broadcasts. */
    suspend fun sources(): List<Source>

    /** As [week], of [teams] only, as the reminders ask for it: one filter for each, in the order given. */
    suspend fun starredWeek(now: Instant, zone: TimeZone, teams: List<String>): Scheduled
}
