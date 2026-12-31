package app.sideline.radio.data

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.carriesGameAt
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

// Which live broadcasts are games, as the next game and a reminder both take them.

/**
 * How long a game's broadcast is open when the API gives it no game record, as it gives none of Iowa's and few of
 * Oklahoma's past two weeks. From a sample of 2,000 on 2026-12-22: games 3.5 to 12 hours, coaches' shows 2.5 at most,
 * and 23 or 24 where the time is not known yet.
 */
private val GAME_WINDOW = 3.hours..12.hours

/** The window of a game with no record whose time is not known yet. */
private val TIME_UNKNOWN_WINDOW = 23.hours..24.hours

private val SHOW_TITLE = Regex("""\b(shows?|countdown)\b""", RegexOption.IGNORE_CASE)

/**
 * Whether this is a broadcast of a game with a time, not a coach's show or a countdown. With an opponent on record it
 * is one whatever its window, which the API often fills with a placeholder (one minute, or hours after the start).
 */
fun ContentItem.isGame(): Boolean = when {
    game?.opponent?.name != null -> !isShow

    // A record without an opponent has not been seen (none of 3,587 on 2026-12-22).
    game != null && carriesGameAt(game.dateInfo?.startDateTime) -> true

    else -> isOpenFor(GAME_WINDOW) && !isShow
}

/**
 * The day in [zone] of a game whose time is not known, listed with no record and a window of a whole day, or null for
 * any other broadcast. Its opening is no start.
 */
fun ContentItem.dayOfGameAtUnknownTime(zone: TimeZone): LocalDate? {
    val end = expireDate?.takeIf { isOpenFor(TIME_UNKNOWN_WINDOW) } ?: return null
    if (game != null || isShow) return null
    // The window starts at its day's midnight in UTC or Central time, which further west is the evening before. Its
    // middle is on the day.
    return (publishDate + (end - publishDate) / 2).toLocalDateTime(zone).date
}

// Read before a "+" only: "Tennessee vs Norfolk St + Mike Keith Show" is the game's own broadcast (2026-12-22).
internal val ContentItem.isShow: Boolean get() = SHOW_TITLE.containsMatchIn(title.orEmpty().substringBefore(" + "))

private fun ContentItem.isOpenFor(windows: ClosedRange<Duration>): Boolean = expireDate?.let { end -> end - publishDate in windows } == true
