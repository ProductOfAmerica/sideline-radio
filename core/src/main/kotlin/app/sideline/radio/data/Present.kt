package app.sideline.radio.data

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.HeldGame
import app.sideline.radio.data.scores.withBoard
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/**
 * [facts] as the listener is shown them at [now]: their status and their crews' read then, the feed's [board] laid
 * over them with the playing game's [hold] ([withBoard]). [zone] is the listener's, for a game with no clock time and no
 * usable date. With [scoresOn] false nothing gives a score or a result away and neither the board nor the hold is read:
 * the row shows as a game with no score yet, its status Varsity Network's.
 */
fun present(facts: BroadcastFacts, now: Instant, zone: TimeZone, board: Board, scoresOn: Boolean, hold: HeldGame? = null): Matchup {
    val status = facts.statusFacts.at(now, zone)
    val showsResult = scoresOn && when (status) {
        is BroadcastStatus.OnAir, is BroadcastStatus.Final, is BroadcastStatus.Replay -> true

        // A game not started has no score: the API gave none for any of the 118 not yet open on
        // 2026-12-05, and a score under "Pregame" would contradict it, as one would "Time TBD".
        is BroadcastStatus.StartsAt, is BroadcastStatus.Pregame, is BroadcastStatus.Untimed -> false
    }
    val row = Matchup(
        id = facts.id,
        title = facts.title,
        home = if (showsResult) facts.home else facts.home.withoutScore(),
        away = if (showsResult) facts.away else facts.away?.withoutScore(),
        sport = facts.sport,
        status = status,
        streamUrl = facts.streamUrl,
        sourceUids = facts.sourceUids,
        genderedSport = facts.genderedSport,
        conference = facts.conference,
        school = facts.school,
        crew = facts.crew,
        game = if (scoresOn) facts.game else facts.game?.withoutResult(status),
        crews = facts.crews.map { crew -> Crew(id = crew.id, label = crew.label, school = crew.school, status = crew.statusFacts.at(now, zone), streamUrl = crew.streamUrl) },
        carriesGame = facts.carriesGame,
        feedKey = facts.feedKey,
        gameScore = null,
    )
    return if (scoresOn) row.withBoard(board, hold) else row
}

/** The status [this] has at [now] by Varsity Network alone, with no board: the one [present] starts from. */
fun BroadcastFacts.statusAt(now: Instant, zone: TimeZone): BroadcastStatus = statusFacts.at(now, zone)

/** These items' [BroadcastFacts], each finding its school's logo in the whole list ([facts]). */
fun List<ContentItem>.facts(): List<BroadcastFacts> = map { item -> item.facts(held = this) }

/**
 * [facts] of a list, made again only for another list, told apart by identity: a selector runs at each change of the
 * state, and the lists of the catalog change far less often. Safe to share between threads.
 */
class FactsMemo {
    @Volatile
    private var last: Pair<List<ContentItem>, List<BroadcastFacts>>? = null

    fun of(items: List<ContentItem>): List<BroadcastFacts> {
        last?.let { (seen, facts) -> if (seen === items) return facts }
        return items.facts().also { facts -> last = items to facts }
    }
}

/** The status this item's row has at [now] by Varsity Network alone, as [BroadcastFacts.statusAt], without making its facts. */
fun ContentItem.statusAt(now: Instant, zone: TimeZone): BroadcastStatus = statusFacts().at(now, zone)
