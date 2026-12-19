package app.sideline.radio.data

import app.sideline.radio.data.api.Alternate
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.DateInfo
import app.sideline.radio.data.api.Game
import app.sideline.radio.data.api.GameResult
import app.sideline.radio.data.api.carriesGameAt
import app.sideline.radio.data.api.streamUrl
import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.feedKey
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * The one place a live broadcast's status is worked out, from when it opens ([opens], publishDate),
 * its game's start, its end ([endsAt], expireDate) and whether its game is over ([gameOver]); [untimedStatus] when its
 * game has no clock time. A game start at or before the opening (none among 126 games on
 * 2026-12-05) has no pregame: the row shows it until the opening, then "On air". A result counts
 * from the game's start only, as a score does.
 */
internal fun liveStatus(opens: Instant, gameStart: Instant?, endsAt: Instant?, now: Instant, gameOver: Boolean = false): BroadcastStatus {
    val start = gameStart ?: opens
    return when {
        now < opens -> BroadcastStatus.StartsAt(start, opens, endsAt)
        now < start -> BroadcastStatus.Pregame(start, endsAt)
        gameOver -> BroadcastStatus.Final(endsAt)
        else -> BroadcastStatus.OnAir(endsAt)
    }
}

/**
 * The API posts a result's status ("W" or "L") and both scores together once a game is over: on
 * 2026-12-05, 5 of 128 games had them, exactly those over, and a game watched for 45 minutes had
 * none throughout. Anything less has not been seen and does not count. The status's value is not checked.
 */
internal fun GameResult?.isOver(): Boolean = this != null && !status.isNullOrBlank() && !teamScore.isNullOrBlank() && !opponentScore.isNullOrBlank()

/** When a broadcast can be played: from [opens] (publishDate) until [endsAt] (expireDate), when the API gives an end. */
data class BroadcastWindow(val opens: Instant, val endsAt: Instant?)

/**
 * A broadcast as the API gives it, with no clock in it: what [present] makes its row of at any moment. [home] and
 * [away] carry the API's result whenever it gives one, and [game] all its links; whether a row shows them is
 * [present]'s to decide. The rest is as [Matchup] has it.
 */
data class BroadcastFacts(
    val id: String,
    val title: String,
    val home: Side,
    val away: Side?,
    val sport: String?,
    val streamUrl: String?,
    val sourceUids: List<String>,
    val genderedSport: Sport?,
    val conference: Conference?,
    val school: School?,
    val crew: String,
    val game: GameDetails?,
    val crews: List<CrewFacts>,
    val carriesGame: Boolean,
    val feedKey: FeedKey?,
    val statusFacts: StatusFacts,
)

/** One of [BroadcastFacts.crews], as a [Crew] is of [Matchup.crews]. */
data class CrewFacts(val id: String, val label: String?, val school: School?, val streamUrl: String?, val statusFacts: StatusFacts)

/**
 * What a broadcast's status is read from ([at]): its [window], whether it [isLive], and its game's [dateInfo] and
 * whether that game is over ([gameOver], [isOver] of its result), which for an alternate are the linked item's.
 */
data class StatusFacts(val isLive: Boolean, val window: BroadcastWindow, val dateInfo: DateInfo?, val gameOver: Boolean) {
    /** The status at [now]. [zone] is the listener's, for a game with no clock time and no usable date. */
    internal fun at(now: Instant, zone: TimeZone): BroadcastStatus {
        // On the API's date, or with no usable one on the day its window opens where the listener is:
        // a guess at the day, never a clock time.
        fun untimed(kind: BroadcastStatus.Untimed.Kind) = untimedStatus(kind, dateInfo?.date ?: window.opens.toLocalDateTime(zone).date, window, now, gameOver)
        return when {
            !isLive -> BroadcastStatus.Replay(dateInfo?.startDateTime ?: window.opens)

            // The flag wins over any startDateTime with it; none was seen with one.
            dateInfo?.tbd == true -> untimed(BroadcastStatus.Untimed.Kind.TimeTbd)

            dateInfo?.allDay == true -> untimed(BroadcastStatus.Untimed.Kind.AllDay)

            else -> liveStatus(opens = window.opens, gameStart = dateInfo?.startDateTime, endsAt = window.endsAt, now = now, gameOver = gameOver)
        }
    }
}

/** This item's [BroadcastFacts]. [held] is what the screen has to find the logo of a school without one in ([schoolLogo]): by default this item alone. */
fun ContentItem.facts(held: List<ContentItem> = listOf(this)): BroadcastFacts {
    val source = sources.firstOrNull()
    val result = game?.result
    val title = title ?: source?.name.orEmpty()
    val school = source?.toSchool(held)
    val homeName = game?.school?.name ?: source?.name
    // This broadcast is among them.
    val linked = alternates.mapNotNull { it.linked() }
    fun sharesSchool(id: String, school: School?) = school != null && linked.any { it.id != id && it.school?.id == school.id }
    val home = Side(
        name = homeName?.let(::shortTeamName),
        logoUrl = schoolLogo(source, game, held),
        score = result?.teamScore?.takeIf { it.isNotBlank() },
        schoolId = game?.school?.globalId ?: source?.globalSchoolId,
    )
    val away = game?.opponent?.name?.let { opponent ->
        Side(
            name = shortTeamName(opponent),
            logoUrl = game.opponent.logo,
            score = result?.opponentScore?.takeIf { text -> text.isNotBlank() },
            schoolId = game.opponent.globalId,
        )
    }
    return BroadcastFacts(
        id = contentUid,
        title = title,
        home = home,
        away = away,
        sport = game?.sportGlobalShortname?.let(SPORT_LABELS::get),
        streamUrl = streamUrl(),
        sourceUids = sources.map { it.sourceUid },
        genderedSport = (listOfNotNull(game?.sportGlobalShortname) + contexts.mapNotNull { it.sportGlobalShortname }).firstNotNullOfOrNull(::sportOf),
        conference = contexts.firstNotNullOfOrNull { context -> context.conferenceShortname?.let(::conferenceOf) },
        school = school,
        crew = schoolCrew(school, sharesSchool(contentUid, school)) ?: title,
        game = game?.details(),
        crews = linked.filter { it.id != contentUid }.map { other ->
            other.toCrew(sharesSchool = sharesSchool(other.id, other.school), itemIsLive = isLive, game = game)
        },
        carriesGame = carriesGameAt(game?.dateInfo?.startDateTime),
        // By the names the row shows. A "tbd" or all-day game has no startDateTime, and so no key.
        feedKey = feedKey(sport = game?.sportGlobalShortname, start = game?.dateInfo?.startDateTime, home = home.name, away = away?.name),
        statusFacts = statusFacts(),
    )
}

/** What this item's status is read from: its window, whether it is live, and its game's time and result. */
internal fun ContentItem.statusFacts(): StatusFacts = StatusFacts(isLive = isLive, window = BroadcastWindow(opens = publishDate, endsAt = expireDate), dateInfo = game?.dateInfo, gameOver = game?.result.isOver())

/** What the statuses of this item's row are read from: its own ([statusFacts]), then each of its crews' ([BroadcastFacts.crews]), as [facts] makes them. */
internal fun ContentItem.statusFactsWithCrews(): List<StatusFacts> = listOf(statusFacts()) +
    alternates.mapNotNull { alternate -> alternate.linked()?.takeIf { crew -> crew.id != contentUid }?.statusFacts(itemIsLive = isLive, game = game) }

/** [liveStatus] for a game on [day] with no clock time. Its result counts from the opening, as for a broadcast with no game start. */
private fun untimedStatus(kind: BroadcastStatus.Untimed.Kind, day: LocalDate, window: BroadcastWindow, now: Instant, gameOver: Boolean): BroadcastStatus = when {
    now < window.opens -> BroadcastStatus.UntimedNotOpen(day, kind, opens = window.opens, endsAt = window.endsAt)
    gameOver -> BroadcastStatus.Final(window.endsAt)
    else -> BroadcastStatus.UntimedOpen(day, kind, window.endsAt)
}

/** An alternate as a crew is made from it. */
private data class Linked(val id: String, val title: String?, val window: BroadcastWindow, val isLive: Boolean?, val streamUrl: String?, val school: School?) {
    /** This broadcast as a crew of the item's [game], as the API gives an alternate no game of its own. [sharesSchool] when another linked broadcast is by its school. */
    fun toCrew(sharesSchool: Boolean, itemIsLive: Boolean, game: Game?) = CrewFacts(
        id = id,
        label = schoolCrew(school, sharesSchool) ?: title,
        school = school,
        streamUrl = streamUrl,
        statusFacts = statusFacts(itemIsLive, game),
    )

    /** What its status as a crew of the item's [game] is read from. Its live flag is the item's when the API leaves it out. */
    fun statusFacts(itemIsLive: Boolean, game: Game?) = StatusFacts(isLive = isLive ?: itemIsLive, window = window, dateInfo = game?.dateInfo, gameOver = game?.result.isOver())
}

/** Null for one without an id or an opening, which cannot be played or placed. */
private fun Alternate.linked(): Linked? {
    val id = contentUid
    val opens = publishDate
    if (id == null || opens == null) return null
    return Linked(id, title, BroadcastWindow(opens = opens, endsAt = expireDate), isLive, streamUrl(), sources.firstOrNull()?.toSchool())
}

// Two linked broadcasts by one school (an English and a Spanish call, a game and its tailgate
// show) would both read "Oklahoma crew", so those go by their titles, as one with no school does.
private fun schoolCrew(school: School?, sharesSchool: Boolean): String? = if (school == null || sharesSchool) null else "${school.name} crew"

private fun Game.details() = GameDetails(
    site = when (location?.han) {
        "H" -> Site.Home

        "A" -> Site.Away

        "N" -> Site.Neutral

        // Only these three were seen (596 games, 2026-12-05).
        else -> null
    },
    city = location?.name.filled(),
    venue = location?.facility.filled(),
    tv = tv?.name.filled(),
    tournament = tournament?.name.filled(),
    liveStatsUrl = links?.livestats?.url.webPage(),
    watchUrl = links?.video?.url.webPage(),
    boxScoreUrl = links?.boxscore?.url.webPage(),
)

private fun String?.filled(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

private fun String?.webPage(): String? = filled()?.takeIf { it.startsWith("http") }
