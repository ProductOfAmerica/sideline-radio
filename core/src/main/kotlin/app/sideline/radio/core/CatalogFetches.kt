package app.sideline.radio.core

import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.reasonFor
import app.sideline.radio.rules.requestFailure
import java.io.IOException

/**
 * Carries out the [Core]'s [CoreStep.FetchList]s: each through [content] in the scope of [running], at the time and in the zone [clock]
 * gives, and [post]s what it brings back. A request that a newer one for its list replaces is
 * cancelled ([LatestWins]), so that it does not save an older list over the newer one (ContentApi.liveAndUpcoming).
 */
class CatalogFetches(
    private val content: ContentSource,
    private val running: LatestWins<CatalogList>,
    private val clock: Clock,
    private val post: (CoreEvent) -> Unit,
    /** The words a failed list shows for the failure. */
    private val failure: (IOException) -> String = { exception -> reasonFor(requestFailure(exception)) },
) {
    /** Called from the [Core]'s loop only, so never twice at once. */
    fun perform(step: CoreStep.FetchList) {
        val fetch = suspend {
            val from = if (step.revalidate) content.revalidating else content
            val now = clock.now()
            val where = clock.zone()
            when (step.list) {
                CatalogList.Today -> CatalogEvent.TodayFetched(step.request, fetched { from.today(now, where) })
                CatalogList.Week -> CatalogEvent.WeekFetched(step.request, fetched { from.week(now, where) })
                CatalogList.Schools -> CatalogEvent.SchoolsFetched(step.request, fetched { from.sources() })
                CatalogList.Starred -> CatalogEvent.StarredFetched(step.request, fetched { starredWeek(now, where, step.teams, from.starredWeek(now, where, step.teams)) })
            }
        }
        running.run(step.list, fetch) { fetched -> post(fetched) }
    }

    private suspend fun <T> fetched(fetch: suspend () -> T): LoadEvent<T> = try {
        LoadEvent.Arrived(fetch())
    } catch (exception: IOException) {
        LoadEvent.LoadFailed(failure(exception))
    }
}
