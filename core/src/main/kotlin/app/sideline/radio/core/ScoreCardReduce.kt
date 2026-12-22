package app.sideline.radio.core

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.facts
import app.sideline.radio.data.present
import app.sideline.radio.reminders.LEAD
import app.sideline.radio.rules.detail
import app.sideline.radio.rules.playingScore
import app.sideline.radio.rules.startsWords
import app.sideline.radio.rules.untimedLabel
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** [event] applied to the followed games. Their cards are made after, in [carded]. */
internal fun CoreState.after(event: ScoreCardEvent): CoreTurn = when (event) {
    is ScoreCardEvent.Followed -> CoreTurn(follow(event.item))
    is ScoreCardEvent.Unfollowed -> unfollow(event.contentUid)
}

/**
 * [this] turn with each followed game's card made again, and each that reads otherwise than the one handed on posted
 * ([ScoreCardStep.Post]). Nothing until the switches and the snapshot are read.
 */
internal fun CoreTurn.carded(): CoreTurn {
    if (state.choices.switches == null || state.snapshot == null || state.scoreCards.games.isEmpty()) return this
    val cards = state.scoreCards.games.map(state::card).associateBy(ScoreCard::contentUid)
    if (cards == state.scoreCards.posted) return this
    val changed = cards.values.filter { card -> card != state.scoreCards.posted[card.contentUid] }
    return CoreTurn(state.copy(scoreCards = state.scoreCards.copy(posted = cards)), steps + changed.map(ScoreCardStep::Post))
}

private fun CoreState.follow(item: ContentItem): CoreState {
    val followed = scoreCards.games.any { game -> game.contentUid == item.contentUid }
    val games = if (followed) scoreCards.games else scoreCards.games + item
    // Posted again even when followed already, as its card may no longer be showing.
    return copy(scoreCards = scoreCards.copy(games = games, posted = scoreCards.posted - item.contentUid))
}

private fun CoreState.unfollow(contentUid: String): CoreTurn {
    val cards = scoreCards.copy(games = scoreCards.games.without(contentUid), posted = scoreCards.posted - contentUid)
    // Whatever posted holds: a card can be showing from an earlier process.
    return CoreTurn(copy(scoreCards = cards), listOf(ScoreCardStep.Cancel(contentUid)))
}

/** These games without [contentUid]'s: this list itself when it is not among them. */
private fun List<ContentItem>.without(contentUid: String): List<ContentItem> = if (none { game -> game.contentUid == contentUid }) this else filterNot { game -> game.contentUid == contentUid }

/** The card of the followed [item], through the board and the playing game's hold, as the listener is shown its row. */
private fun CoreState.card(item: ContentItem): ScoreCard {
    val row = present(item.facts(), now, zone, board, scoresOn = true, hold)
    val key = checkNotNull(row.feedKey) { "A followed game has a feed key: ${item.contentUid}" }
    val away = checkNotNull(row.away) { "A followed game has an opponent: ${item.contentUid}" }
    val due = now >= key.start - LEAD
    val countsDown = due && row.status is BroadcastStatus.NotStarted && key.start > now
    val score = row.gameScore
    val playing = score?.let(key::playingScore)
    return ScoreCard(
        contentUid = item.contentUid,
        title = playing?.title ?: "${row.home.name.orEmpty()} v ${away.name}",
        line = playing?.detail(zone) ?: scorelessLine(row, key.start),
        chip = score?.let { "${it.home}-${it.away}" } ?: "".takeUnless { countsDown },
        startsAt = key.start.takeIf { countsDown },
        homeLogo = row.home.logoUrl,
        awayLogo = away.logoUrl,
        promoted = due,
    )
}

/** The line of a card of [row], whose game starts at [start], while it has no score: when that is, or what is waited for. */
private fun CoreState.scorelessLine(row: Matchup, start: Instant): String = when (val status = row.status) {
    is BroadcastStatus.NotStarted -> if (start > now) startsWords(start, now.toLocalDateTime(zone).date, zone) else "Not started yet"
    is BroadcastStatus.OnAir -> "Waiting for the score"
    is BroadcastStatus.Untimed -> untimedLabel(status.kind)
    is BroadcastStatus.Final, is BroadcastStatus.Replay -> "Final"
}
