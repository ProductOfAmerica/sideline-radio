package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.api.UPCOMING_DAYS
import app.sideline.radio.data.api.hasEnded
import app.sideline.radio.data.api.upcomingRequest
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.couldNotLoad
import app.sideline.radio.rules.next
import app.sideline.radio.rules.owedRetry
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * As long as the HTTP cache keeps a content list (ApiFreshnessInterceptor), so a need inside it asks no more of the
 * network than the screens' own requests did.
 */
val FRESH_FOR: Duration = 60.seconds

/** How old the last copy of today's list may be and still stand in for a surface that does not ask for it. */
val TODAY_KEPT_FOR: Duration = 12.hours

/** The content API's lists that several surfaces read: the [Catalog] fetches each once for all of them. */
enum class CatalogList {
    /** Live and scheduled broadcasts from 12 hours ago to the end of the day, unfiltered. */
    Today,

    /** The seven days after today. */
    Week,

    /** Every school and network that broadcasts. */
    Schools,

    /**
     * The seven days after today, of the teams the reminders are for ([remindedTeams]) only: what the reminders ask
     * for, in the app and from the daily job.
     */
    Starred,
}

/** The [CatalogList]s as the core holds them. */
data class Catalog(
    val today: Listing<List<ContentItem>> = Listing(),
    val week: Listing<Scheduled> = Listing(),
    val schools: Listing<List<Source>> = Listing(),
    val starred: Listing<StarredWeek> = Listing(),
    /** The teams the latest request for [starred] asked about, sorted: none before the first. */
    val starredAsked: List<String> = emptyList(),
    /** Whether the copy of today's list kept on this device has been read in, there being one or not. */
    val restored: Boolean = false,
    /** The number of the last request made for any list: each takes the next. */
    val requests: Long = 0,
    /** How many times the network has come back in this process. */
    val returns: Int = 0,
)

/** One list of the [Catalog]: what it holds, as of when, and its requests. */
data class Listing<out T>(
    /** As a screen shows it. A failed refresh keeps the list it had ([next]). */
    val load: Load<T> = Load.Loading,
    /** When the list [load] holds was answered, or saved for a copy read from this device. Null while it holds none. */
    val asOf: Instant? = null,
    val asking: Asking = Asking(),
)

/** A list's requests, by number. Only the answer to the latest is taken, so an older one cannot land after it. */
data class Asking(
    /** The latest request for the list, or 0 before the first. */
    val asked: Long = 0,
    /** The latest request whose answer or failure has been taken, or null before the first. */
    val settled: Long? = null,
    /** Needed while no host that may fetch was attached: asked for once one attaches. */
    val waiting: Boolean = false,
    /** Whether the latest request asked the server again past the HTTP cache, as a pull to refresh does ([CatalogEvent.Refresh]). */
    val revalidating: Boolean = false,
    /** [Catalog.returns] as the latest request was made. */
    val returns: Int = 0,
) {
    val underWay: Boolean get() = !hasSettled(asked)

    /** Whether the answer or failure of [request], or of a later one, has been taken: always for 0, as requests are numbered from 1. */
    fun hasSettled(request: Long): Boolean = (settled ?: 0L) >= request
}

/**
 * The one freshness rule: a list answered in this process less than [FRESH_FOR] before [now], with no failure or
 * request since, is current, and a need of it asks nothing. A copy read from this device never is.
 */
fun Listing<*>.isFresh(now: Instant): Boolean {
    val answered = asOf ?: return false
    val current = load is Load.Loaded && load.lastRefresh == LastRefresh.Ok
    return current && asking.settled != null && !asking.underWay && now < answered.plus(FRESH_FOR)
}

/** Whether [list] is owed another try: it could not load or refresh, and the network has come back since it was asked for. */
fun Catalog.owesRetry(list: CatalogList): Boolean = owedRetry(this[list].load.couldNotLoad, askedAt = this[list].asking.returns, returns = returns)

operator fun Catalog.get(list: CatalogList): Listing<*> = when (list) {
    CatalogList.Today -> today
    CatalogList.Week -> week
    CatalogList.Schools -> schools
    CatalogList.Starred -> starred
}

/**
 * What the server answered about [teams] for the week after the day it was asked on: [items], which stand for every
 * broadcast of those teams opening from [from] until [until]. A week cut short ([Scheduled.listedUntil]) stands only
 * until the cut, so what was known from then on is kept.
 */
data class StarredWeek(val teams: List<String>, val from: Instant, val until: Instant, val items: List<ContentItem>)

/** [week], the answer to the request for [teams]' week asked at [now] in [zone] ([upcomingRequest]), with the stretch it stands for. */
fun starredWeek(now: Instant, zone: TimeZone, teams: List<String>, week: Scheduled): StarredWeek {
    val tomorrow = now.toLocalDateTime(zone).date.plus(1, DateTimeUnit.DAY)
    val until = week.listedUntil ?: tomorrow.plus(UPCOMING_DAYS, DateTimeUnit.DAY).atStartOfDayIn(zone)
    return StarredWeek(teams, from = tomorrow.atStartOfDayIn(zone), until = until, items = week.items)
}

/**
 * Today's list as a surface that reads it without asking for it has it at [now]: the last answer, or the copy kept on
 * this device, when no more than [TODAY_KEPT_FOR] old, without the broadcasts that have ended. Null when there is none.
 */
fun Catalog.todayListed(now: Instant): List<ContentItem>? {
    val listed = today.load as? Load.Loaded
    val kept = today.keptUntil()?.let { until -> now <= until } == true
    return if (listed != null && kept) listed.value.filterNot { item -> item.hasEnded(now) } else null
}

/**
 * The next moment after [now] at which [todayListed] gives otherwise with nothing else changed: a broadcast it holds
 * ending, or the list growing too old to stand in. Null when none will.
 */
fun Catalog.todayListedChange(now: Instant): Instant? {
    val listed = (today.load as? Load.Loaded)?.value
    val until = today.keptUntil()?.takeIf { until -> now <= until }
    return if (listed == null || until == null) null else (listed.mapNotNull { it.expireDate } + until).filter { it > now }.minOrNull()
}

private fun Listing<*>.keptUntil(): Instant? = asOf?.plus(TODAY_KEPT_FOR)
