package app.sideline.radio.ui.player

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Crew
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.data.playableAt
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.notStartedNotice
import app.sideline.radio.ui.components.CrewOption
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

// The player's crew switch: the broadcasts linked to the loaded one as the same game ([Matchup.crews]).

/**
 * The ids the switch offers for [row], in the order it shows them: [row]'s own first, as the game sheet
 * shows a row's, then its crews in the API's order. Empty when no crew is linked.
 */
internal fun crewOrder(row: Matchup): List<String> = if (row.crews.isEmpty()) emptyList() else listOf(row.id) + row.crews.map(Crew::id)

/**
 * The options in [order] at [now]: one that can play now is choosable; one that cannot is not, and
 * says when it starts, in [zone], in the words of a tap on its row while its window has not opened.
 */
internal fun crewOptions(row: Matchup, order: List<String>, now: Instant, zone: TimeZone): List<CrewOption> = order.map { id ->
    val crew = crewOf(row, id)
    val label = if (crew == null) row.crew else crew.label
    if (crewPlayable(row, id, now) != null) {
        CrewOption.Choosable(id, label)
    } else {
        CrewOption.Unavailable(id, label, notStartedNotice(row.copy(status = crew?.status ?: row.status), now, zone))
    }
}

/** What choosing [id], [row]'s own broadcast or one of its crews, plays at [now]: as a tap on the row would. Null while it cannot play. */
internal fun crewPlayable(row: Matchup, id: String, now: Instant): Playable? {
    val crew = crewOf(row, id)
    return if (crew == null) row.playableAt(now) else row.playableAt(crew, now)
}

/** When the first of [row]'s broadcasts still closed at [now] opens, when the switch then offers it; null when none is waiting. */
internal fun nextOpening(row: Matchup, now: Instant): Instant? = (listOf(row.status) + row.crews.map(Crew::status))
    .mapNotNull { status ->
        when (status) {
            is BroadcastStatus.StartsAt -> status.opens
            is BroadcastStatus.UntimedNotOpen -> status.opens
            is BroadcastStatus.Pregame, is BroadcastStatus.UntimedOpen, is BroadcastStatus.OnAir, is BroadcastStatus.Final, is BroadcastStatus.Replay -> null
        }
    }
    .filter { it > now }
    .minOrNull()

/**
 * The school of whichever broadcast of [details] is currently loaded ([mediaId]), for the player's
 * star button: [Matchup.school] when playing the record's own broadcast, the matching [Crew.school]
 * when switched to a linked crew, and null for podcasts, unresolved items, or crews without a school.
 */
internal fun activeSchool(details: PlayerDetails?, mediaId: String?): School? {
    val row = (details as? PlayerDetails.Broadcast)?.row
    return when {
        row == null -> null
        mediaId == null || mediaId == row.id -> row.school
        else -> row.crews.firstOrNull { it.id == mediaId }?.school
    }
}

/**
 * Whether [options] fit cleanly inside the bottom of the matchup hero card: exactly two crews, both
 * open and choosable (no second "Starts at..." line). Three or more crews, or any unavailable crew
 * with a start note, render below the transport row instead.
 */
internal fun embedCrewsInHero(options: List<CrewOption>): Boolean = options.size == 2 && options.all { it is CrewOption.Choosable }

/** Null for [row]'s own broadcast. Any other [id] must be one of its crews. */
private fun crewOf(row: Matchup, id: String): Crew? = if (id == row.id) null else row.crews.single { it.id == id }
