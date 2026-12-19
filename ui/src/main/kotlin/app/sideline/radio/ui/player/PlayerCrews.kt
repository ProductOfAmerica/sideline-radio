package app.sideline.radio.ui.player

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Crew
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.data.Side
import app.sideline.radio.data.playableAt
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.notStartedNotice
import app.sideline.radio.ui.components.CrewOption
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** The most crews the switch over the timeline holds, side by side. */
private const val SWITCH_CREWS = 2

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
 * The school whose star the title row carries: an episode's, or for a show, the school of whichever of its broadcasts
 * is loaded ([mediaId]), [Matchup.school] for its own and [Crew.school] for a linked crew's. Null for unresolved items,
 * and for a crew or an episode with no school.
 */
internal fun activeSchool(details: PlayerDetails?, mediaId: String?): School? = when (details) {
    is PlayerDetails.Episode -> details.school
    is PlayerDetails.Broadcast -> if (mediaId == null || mediaId == details.row.id) details.row.school else details.row.crews.firstOrNull { it.id == mediaId }?.school
    null -> null
}

/**
 * The school of [side], a team of [row], for the star beside its name: the school of [row]'s own broadcast or of one of
 * its crews by the same name, as the game sheet lists them. Null when none of its broadcasts is that school's.
 */
internal fun schoolOf(row: Matchup, side: Side): School? = (listOfNotNull(row.school) + row.crews.mapNotNull(Crew::school)).firstOrNull { it.name == side.name }

/** Whether the switch over the timeline holds [options]: two side by side. More become a list under the transport. */
internal fun crewsInSwitch(options: List<CrewOption>): Boolean = options.size == SWITCH_CREWS

/** Null for [row]'s own broadcast. Any other [id] must be one of its crews. */
private fun crewOf(row: Matchup, id: String): Crew? = if (id == row.id) null else row.crews.single { it.id == id }
