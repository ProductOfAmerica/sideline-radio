package app.sideline.radio.core

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.facts
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.GameScore
import app.sideline.radio.data.scores.Link
import app.sideline.radio.data.scores.SILENCE
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.data.scores.isMissing
import app.sideline.radio.reminders.LEAD
import app.sideline.radio.rules.playingScore
import app.sideline.radio.rules.startTime
import app.sideline.radio.rules.startsWords
import app.sideline.radio.rules.untimedLabel
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * The card of the followed [item], through the board and the playing game's hold as its row is, so that it never says
 * more than the listener of the game has heard.
 */
internal fun CoreState.card(item: ContentItem): ScoreCard {
    val row = present(item.facts(), now, zone, board, scoresOn = true, hold)
    val key = checkNotNull(row.feedKey) { "A followed game has a feed key: ${item.contentUid}" }
    val away = checkNotNull(row.away) { "A followed game has an opponent: ${item.contentUid}" }
    // A broadcast no longer live is a replay of a game that is over.
    val final = row.status is BroadcastStatus.Final || row.status is BroadcastStatus.Replay
    val missing = !final && now >= key.start && key.isMissing(board, hold)
    val over = final || missing
    val due = now >= key.start - LEAD
    val notStarted = row.status is BroadcastStatus.NotStarted && key.start > now
    // Android counts down to the start in the chip of a card promoted before it.
    val countsDown = !over && due && notStarted
    val reading = if (missing) Reading("Live score not available", chip = "") else reading(row, key.start)
    return ScoreCard(
        contentUid = item.contentUid,
        title = reading.score?.let { key.playingScore(it).title } ?: "${row.home.name.orEmpty()} v ${away.name}",
        line = reading.line,
        chip = reading.chip.takeUnless { countsDown },
        startsAt = key.start.takeIf { countsDown },
        homeLogo = row.home.logoUrl,
        awayLogo = away.logoUrl,
        promoted = !over && due,
        over = over,
    )
}

/** What a card says of its game: its [line], the [score] its title gives, if any, and its [chip], "" for none. */
private data class Reading(val line: String, val score: GameScore? = null, val chip: String)

/** What the card of [row], whose game starts at [start], says. */
private fun CoreState.reading(row: Matchup, start: Instant): Reading = when (val status = row.status) {
    is BroadcastStatus.NotStarted -> Reading(if (start > now) startsWords(start, now.toLocalDateTime(zone).date, zone) else "Not started yet", chip = "")
    is BroadcastStatus.OnAir -> row.gameScore?.let { score -> inPlay(row, score) } ?: Reading("Waiting for the score", chip = "")
    is BroadcastStatus.Untimed -> Reading(untimedLabel(status.kind), chip = "")
    is BroadcastStatus.Final, is BroadcastStatus.Replay -> Reading("Final", row.gameScore ?: row.result(), chip = "")
}

/**
 * A score in play: the clock while the score is being heard of, as of when it was once it is not ([isFresh]), or as far
 * as the listener of the game has heard it, behind live.
 */
private fun CoreState.inPlay(row: Matchup, score: GameScore): Reading {
    val chip = "${score.home}-${score.away}"
    return when (val state = score.state) {
        is ScoreState.Current -> if (isFresh(row)) Reading(state.detail, score, chip) else asOf(score, lastHeardAt() ?: now)
        is ScoreState.AsOf -> asOf(score, state.at)
        is ScoreState.Held -> Reading("${state.detail} · behind live", score, chip)
        ScoreState.Final -> Reading("Final", score, chip = "")
    }
}

private fun CoreState.asOf(score: GameScore, at: Instant): Reading = Reading("as of ${startTime(at, zone)}", score, chip = "")

/** Varsity Network's result of a finished [this], when it has posted one. */
private fun Matchup.result(): GameScore? {
    val ours = home.score ?: return null
    val theirs = away?.score ?: return null
    return GameScore(home = ours, away = theirs, state = ScoreState.Final)
}

/**
 * Whether the score of [row]'s game is heard of as it changes: followed for the cards with the display on, or for its
 * broadcast being played, over a connection heard from in the last [SILENCE].
 */
private fun CoreState.isFresh(row: Matchup): Boolean {
    val lit = listed.values.any { surface -> surface is Listed.Cards && surface.wantsScores }
    val playsIt = playing.wantsAudio && playing.item?.id?.let { id -> id == row.id || row.crews.any { crew -> crew.id == id } } == true
    val heard = lastHeardAt()
    return (lit || playsIt) && heard != null && now - heard < SILENCE
}

/** When the open connection was last heard from; null with none open. */
private fun CoreState.lastHeardAt(): Instant? = (scores.socket.link as? Link.Open)?.heardAt
