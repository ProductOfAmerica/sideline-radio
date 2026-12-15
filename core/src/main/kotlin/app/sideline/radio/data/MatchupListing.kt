package app.sideline.radio.data

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * Rows split by status. [onAir], [finished] and [replays] keep the order they had; [later], which
 * holds the pregame rows and the games with no clock time too, is in [listedOrder].
 */
data class ByStatus(val onAir: List<Matchup>, val later: List<Matchup>, val finished: List<Matchup>, val replays: List<Matchup>)

/** [zone] is the listener's: its days are the ones the lists show. */
fun List<Matchup>.byStatus(zone: TimeZone = TimeZone.currentSystemDefault()): ByStatus {
    val onAir = mutableListOf<Matchup>()
    val later = mutableListOf<Pair<ListedStart, Matchup>>()
    val finished = mutableListOf<Matchup>()
    val replays = mutableListOf<Matchup>()
    for (row in this) {
        when (val status = row.status) {
            is BroadcastStatus.OnAir -> onAir += row
            is BroadcastStatus.NotStarted -> later += ListedStart.At(shownStart(status)) to row
            is BroadcastStatus.Untimed -> later += ListedStart.Untimed(status.day) to row
            is BroadcastStatus.Final -> finished += row
            is BroadcastStatus.Replay -> replays += row
        }
    }
    // The API lists by publishDate, when a broadcast opens, which can be hours before its game.
    return ByStatus(onAir, later.sortedWith(compareBy(listedOrder(zone)) { it.first }).map { it.second }, finished, replays)
}

/** What a row still to come is listed by: the start it shows, or the day of a game with no clock time. */
sealed interface ListedStart {
    data class At(val time: Instant) : ListedStart

    data class Untimed(val day: LocalDate) : ListedStart
}

/** The day this falls on in [zone]. A game with no clock time keeps its day as it is. */
fun ListedStart.dayIn(zone: TimeZone): LocalDate = when (this) {
    is ListedStart.At -> time.toLocalDateTime(zone).date
    is ListedStart.Untimed -> day
}

/** By day in [zone], then by start: a game with no clock time goes after the timed games of its day. */
fun listedOrder(zone: TimeZone): Comparator<ListedStart> = compareBy<ListedStart> { it.dayIn(zone) }.thenComparator { a, b ->
    when (a) {
        is ListedStart.At -> when (b) {
            is ListedStart.At -> a.time.compareTo(b.time)
            is ListedStart.Untimed -> -1
        }

        is ListedStart.Untimed -> when (b) {
            is ListedStart.At -> 1
            is ListedStart.Untimed -> 0
        }
    }
}
