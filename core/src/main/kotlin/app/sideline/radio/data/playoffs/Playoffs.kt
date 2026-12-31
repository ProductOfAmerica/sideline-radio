package app.sideline.radio.data.playoffs

import app.sideline.radio.data.playoffs.EspnSchedule.Fbs
import app.sideline.radio.data.playoffs.EspnSchedule.Fcs
import app.sideline.radio.data.playoffs.EspnSchedule.MensBasketball
import app.sideline.radio.data.playoffs.EspnSchedule.WomensBasketball

/** The content API's sport key. */
private const val FOOTBALL = "football"

/**
 * Playoffs whose every game ESPN lists by day, so that a school with no game there does not play that day: of Division I
 * games with a record and a result it had each of 1,006 in football (2026-08-29 to 12-30) and 2,752 in basketball
 * (2026-02-26 to 04-08 and December) on its day. Baseball and softball are not here: it had 44 of 590 baseball games of
 * May and June on none, and no game of North Dakota State's (measured 2026-12-31).
 */
internal enum class Playoffs(
    /** The sport keys its broadcasts are filed under. With null, those filed under none too (Iowa's), for a [named] that is no other sport's. */
    val sports: Set<String?>,
    /** What a broadcast's title and ESPN's [EspnGame.round] both call it. */
    val named: Regex,
    val schedules: List<EspnSchedule>,
    /**
     * How many days ahead a round is looked up: no further than ESPN is sure to list each of its games, with its teams or as
     * not decided. A game it has yet to add would look the same as its school not playing.
     */
    val daysAhead: Int,
) {
    /** ESPN lists every round from the start: the semifinals and the final were there, not decided, before the quarterfinals (2026-12-31). */
    CollegeFootballPlayoff(sports = setOf(FOOTBALL, null), named = Regex("""\b(CFP|College Football Playoff)\b"""), schedules = listOf(Fbs), daysAhead = 45),

    /** Rounds are at least six days apart, so by then the one before is over. */
    FcsPlayoffs(sports = setOf(FOOTBALL, null), named = Regex("""\bFCS\b"""), schedules = listOf(Fcs), daysAhead = 5),

    /**
     * Rounds are often a day apart, and ESPN lists none of a conference's before its bracket is out, so only the day's own are
     * looked up. On both schedules, as a women's game can be filed as a men's (Marshall's in the Sun Belt tournament, 2026-03-06).
     */
    BasketballTournaments(
        sports = setOf("mbball", "wbball"),
        named = Regex("""\b(tourn(ament)?|championship|(quarter|semi)finals?|NCAA|W?NIT|WBIT)\b""", RegexOption.IGNORE_CASE),
        schedules = listOf(MensBasketball, WomensBasketball),
        daysAhead = 0,
    ),
}
