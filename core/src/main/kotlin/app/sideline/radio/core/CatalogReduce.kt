package app.sideline.radio.core

import app.sideline.radio.data.api.hasEnded
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.next
import kotlin.time.Instant

/** What the [Catalog] does with an event: the catalog after it, and the steps to carry out. */
internal data class CatalogTurn(val catalog: Catalog, val steps: List<CoreStep> = emptyList())

/** [event] applied at [now], with [hosts] attached and [teams] those the reminders are for ([remindedTeams]). */
internal fun Catalog.after(event: CatalogEvent, now: Instant, hosts: Hosts, teams: List<String>): CatalogTurn = when (event) {
    is CatalogEvent.Needed -> need(event.list, now, hosts, teams)
    is CatalogEvent.Refresh -> if (hosts.mayFetch(event.list) && asks(event.list, teams)) ask(event.list, revalidate = true, teams) else CatalogTurn(this)
    CatalogEvent.NetworkReturned -> CatalogTurn(copy(returns = returns + 1))
    is CatalogEvent.TodayFetched -> CatalogTurn(copy(today = today.settle(event.request, event.result, now)))
    is CatalogEvent.WeekFetched -> CatalogTurn(copy(week = week.settle(event.request, event.result, now)))
    is CatalogEvent.SchoolsFetched -> CatalogTurn(copy(schools = schools.settle(event.request, event.result, now)))
    is CatalogEvent.StarredFetched -> CatalogTurn(copy(starred = starred.settle(event.request, event.result, now)))
}

/** The lists needed while no host could fetch them, asked for at [now] if [hosts], one just attached, now can. */
internal fun Catalog.attached(now: Instant, hosts: Hosts, teams: List<String>): CatalogTurn = CatalogList.entries.filter { list -> this[list].asking.waiting }
    .fold(CatalogTurn(this)) { turn, list -> turn.then(turn.catalog.need(list, now, hosts, teams)) }

/**
 * Whether [list] may be fetched with [this] attached: any list for a screen, or for the media service and what a car
 * browses; and the starred teams' week for the daily job, the one request it makes.
 */
internal fun Hosts.mayFetch(list: CatalogList): Boolean = Host.Screen in this || Host.Playback in this || (list == CatalogList.Starred && Host.DailyJob in this)

/**
 * Today with [kept], the copy read in at process start, which stands in only until an answer arrives, and stays if that
 * fails: at [now], only when it is no more than [TODAY_KEPT_FOR] old, and without the broadcasts that have ended.
 */
internal fun Catalog.restoredWith(kept: KeptToday?, now: Instant): Catalog {
    val items = kept?.takeUnless { now > it.savedAt.plus(TODAY_KEPT_FOR) }
        ?.items?.filterNot { item -> item.hasEnded(now) }
    val load = today.load
    val withCopy = when {
        kept == null || items == null -> today
        load is Load.Loading -> today.copy(load = Load.Loaded(items, LastRefresh.Ok), asOf = kept.savedAt)
        load is Load.Failed -> today.copy(load = Load.Loaded(items, LastRefresh.Failed), asOf = kept.savedAt)
        else -> today
    }
    return copy(today = withCopy, restored = true)
}

private fun CatalogTurn.then(next: CatalogTurn): CatalogTurn = CatalogTurn(next.catalog, steps + next.steps)

/**
 * [list] needed at [now]: asked for unless it is fresh or a request is under way, and only once [hosts] may fetch it.
 * For the starred teams' week, what is held or asked counts only if it was asked about [teams].
 */
private fun Catalog.need(list: CatalogList, now: Instant, hosts: Hosts, teams: List<String>): CatalogTurn {
    val listing = this[list]
    val current = list != CatalogList.Starred || starredAsked == teams
    val nothingToAsk = !asks(list, teams)
    val covered = current && (listing.asking.underWay || listing.isFresh(now))
    return when {
        nothingToAsk || covered -> CatalogTurn(with(list, listing.asking.copy(waiting = false)))
        hosts.mayFetch(list) -> ask(list, revalidate = false, teams)
        else -> CatalogTurn(with(list, listing.asking.copy(waiting = true)))
    }
}

/** Whether there is anything to ask for [list]: not for the starred teams' week of no team, which would be every team's. */
private fun asks(list: CatalogList, teams: List<String>): Boolean = list != CatalogList.Starred || teams.isNotEmpty()

/** A request for [list], numbered above every earlier one, so that it replaces any under way: of [teams], for the starred teams' week. */
private fun Catalog.ask(list: CatalogList, revalidate: Boolean, teams: List<String>): CatalogTurn {
    val request = requests + 1
    val asking = this[list].asking.copy(asked = request, waiting = false, revalidating = revalidate, returns = returns)
    val starred = list == CatalogList.Starred
    val asked = with(list, asking).copy(requests = request, starredAsked = if (starred) teams else starredAsked)
    return CatalogTurn(asked, listOf(CoreStep.FetchList(list, request, revalidate, teams = if (starred) teams else emptyList())))
}

private fun Catalog.with(list: CatalogList, asking: Asking): Catalog = when (list) {
    CatalogList.Today -> copy(today = today.copy(asking = asking))
    CatalogList.Week -> copy(week = week.copy(asking = asking))
    CatalogList.Schools -> copy(schools = schools.copy(asking = asking))
    CatalogList.Starred -> copy(starred = starred.copy(asking = asking))
}

/** The answer or failure of [request] at [now], taken only if it is the latest asked. */
private fun <T> Listing<T>.settle(request: Long, result: LoadEvent<T>, now: Instant): Listing<T> {
    if (request != asking.asked) return this
    val answeredAt = if (result is LoadEvent.Arrived) now else asOf
    return Listing(load.next(result), answeredAt, asking.copy(settled = request))
}
