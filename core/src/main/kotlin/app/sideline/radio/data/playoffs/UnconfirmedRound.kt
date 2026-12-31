package app.sideline.radio.data.playoffs

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.isShow
import app.sideline.radio.data.shortTeamName
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** A title that names an opponent, decided or not: "Indiana vs. TBD". */
private val AGAINST = Regex("""\svs?\.?\s""", RegexOption.IGNORE_CASE)

/** A game whose time is not known yet is open for a day; anything longer says nothing of when it is. */
private val LONGEST_WINDOW = 1.days

/**
 * A live broadcast of a playoff round with no game record: only its school's word that it plays, which many give for every
 * round they may reach. [school] is as ESPN names it, and [dates] are the days its window touches in [ESPN_ZONE].
 */
internal data class UnconfirmedRound(val playoffs: Playoffs, val school: String, val dates: List<LocalDate>) {

    /** The days of ESPN's schedule that say whether [school] plays. */
    fun asked(): List<EspnDay> = playoffs.schedules.flatMap { schedule -> dates.map { date -> EspnDay(schedule, date) } }

    /**
     * Whether the [games] of the days [asked] show that [school] does not play: they hold a game of these playoffs, every
     * team in them is decided, and none is [school]. False while any day has no answer.
     */
    fun isRuledOutBy(games: Map<EspnDay, List<EspnGame>?>): Boolean {
        val listed = asked().flatMap { day -> games[day] ?: return false }
        val teams = listed.flatMap(EspnGame::teams)
        return listed.any { game -> playoffs.named.isIn(game.round) } && null !in teams && school !in teams
    }
}

/**
 * This broadcast as an [UnconfirmedRound], or null for any other, and for one of a school ESPN is not known to name or
 * later than ESPN is sure to list. [today] is the day in [ESPN_ZONE].
 */
internal fun ContentItem.unconfirmedRound(today: LocalDate): UnconfirmedRound? {
    val saysItPlays = isLive && game == null && AGAINST.isIn(title)
    if (!saysItPlays || isShow) return null
    val playoffs = Playoffs.entries.firstOrNull { playoffs -> isOf(playoffs) } ?: return null
    val school = sources.firstOrNull()?.let { source -> espnName(shortTeamName(source.name)) } ?: return null
    val dates = espnDates()?.takeIf { dates -> dates.last() <= today.plus(playoffs.daysAhead, DateTimeUnit.DAY) } ?: return null
    return UnconfirmedRound(playoffs, school, dates)
}

/**
 * These without the playoff rounds their schools did not reach. Many schools list each round they may play once a bracket
 * is out, and leave them there when they lose: Indiana's CFP quarterfinal was still listed two weeks after it lost in the
 * first round (2026-12-31). [espn] is asked only about such broadcasts, and one it does not rule out
 * ([UnconfirmedRound.isRuledOutBy]) stays.
 */
suspend fun List<ContentItem>.withoutRoundsNotReached(now: Instant, espn: EspnDays): List<ContentItem> {
    val today = now.toLocalDateTime(ESPN_ZONE).date
    val rounds = mapNotNull { item -> item.unconfirmedRound(today)?.let { round -> item.contentUid to round } }.toMap()
    if (rounds.isEmpty()) return this
    val days = rounds.values.flatMapTo(LinkedHashSet(), UnconfirmedRound::asked)
    val games = coroutineScope { days.map { day -> async { day to espn.games(day) } }.awaitAll() }.toMap()
    return filterNot { item -> rounds[item.contentUid]?.isRuledOutBy(games) == true }
}

private fun ContentItem.isOf(playoffs: Playoffs): Boolean {
    val sports = contexts.mapNotNull { context -> context.sportGlobalShortname }.distinct()
    return sports.size <= 1 && sports.singleOrNull() in playoffs.sports && playoffs.named.isIn(title)
}

private fun Regex.isIn(text: String?): Boolean = text != null && containsMatchIn(text)

/** The days this broadcast's window touches in [ESPN_ZONE], or null for a window longer than [LONGEST_WINDOW]. */
private fun ContentItem.espnDates(): List<LocalDate>? {
    val end = expireDate ?: publishDate
    if (end - publishDate > LONGEST_WINDOW) return null
    return listOf(publishDate, end).map { time -> time.toLocalDateTime(ESPN_ZONE).date }.distinct()
}
