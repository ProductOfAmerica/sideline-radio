package app.sideline.radio.core

import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.facts
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.GameScore
import app.sideline.radio.data.scores.Link
import app.sideline.radio.data.scores.SILENCE
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.data.scores.isMissing
import app.sideline.radio.reminders.LEAD
import app.sideline.radio.rules.map
import app.sideline.radio.rules.playingScore
import app.sideline.radio.rules.startTime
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
 * ([ScoreCardStep.Post]). A game that is over, or that the feed turns out not to have, ends its follow with a last card
 * ([ScoreCardStep.Finish]); with scores off, every follow ends and its card goes. The service's alarm follows
 * ([ScoreCardStep.AlarmAt]). Nothing until the switches and the snapshot are read.
 */
internal fun CoreTurn.carded(): CoreTurn {
    val switches = state.choices.switches
    if (switches == null || state.snapshot == null || (state.scoreCards.games.isEmpty() && state.scoreCards.alarmAt == null)) return this
    return (if (switches.scores) worked() else cleared()).alarmed()
}

/**
 * [this] turn with each followed game as the catalog's lists now have it, today's before the week's, when they or the
 * follows changed since [before]: a moved start, or Varsity Network's result. Done before the rows and the wake are
 * worked out from the games.
 */
internal fun CoreTurn.refreshed(before: CoreState): CoreTurn {
    val cards = state.scoreCards
    val catalog = state.catalog
    val moved = catalog.today !== before.catalog.today || catalog.week !== before.catalog.week || cards.games !== before.scoreCards.games
    if (!moved || cards.games.isEmpty()) return this
    val listed = catalog.today.load.listed().asSequence() + catalog.week.load.map(Scheduled::items).listed()
    // A copy without its clock time or its opponent says less than the one followed.
    val games = cards.games.map { game -> listed.firstOrNull { item -> item.contentUid == game.contentUid && item.facts().feedKey != null } ?: game }
    return if (games == cards.games) this else CoreTurn(state.copy(scoreCards = cards.copy(games = games)), steps)
}

/**
 * These cards once the followed games [kept] in the snapshot are read in: those, less any unfollowed already, with any
 * followed already.
 */
internal fun ScoreCards.restored(kept: List<ContentItem>): ScoreCards {
    val replaced = unfollowed + games.map(ContentItem::contentUid)
    return copy(games = if (replaced.isEmpty()) kept else kept.without(replaced) + games)
}

private fun CoreState.follow(item: ContentItem): CoreState {
    val followed = scoreCards.games.any { game -> game.contentUid == item.contentUid }
    val games = if (followed) scoreCards.games else scoreCards.games + item
    // Posted again even when followed already, as its card may no longer be showing.
    return copy(scoreCards = scoreCards.copy(games = games, unfollowed = scoreCards.unfollowed - item.contentUid, posted = scoreCards.posted - item.contentUid))
}

private fun CoreState.unfollow(contentUid: String): CoreTurn {
    val cards = scoreCards.copy(games = scoreCards.games.without(setOf(contentUid)), unfollowed = scoreCards.unfollowed + contentUid, posted = scoreCards.posted - contentUid)
    // Whatever posted holds: a card can be showing from an earlier process.
    return CoreTurn(copy(scoreCards = cards), listOf(ScoreCardStep.Cancel(contentUid)))
}

/** These games without [contentUids]'s: this list itself when none is among them. */
private fun List<ContentItem>.without(contentUids: Set<String>): List<ContentItem> = if (none { game -> game.contentUid in contentUids }) this else filterNot { game -> game.contentUid in contentUids }

private fun CoreTurn.cleared(): CoreTurn {
    val cancelled = state.scoreCards.games.map { game -> ScoreCardStep.Cancel(game.contentUid) }
    return CoreTurn(state.copy(scoreCards = state.scoreCards.copy(games = emptyList(), posted = emptyMap())), steps + cancelled)
}

private fun CoreTurn.worked(): CoreTurn {
    val cards = state.scoreCards
    val (over, live) = cards.games.map(state::card).partition(ScoreCard::over)
    val posted = live.associateBy(ScoreCard::contentUid)
    if (over.isEmpty() && posted == cards.posted) return this
    val handed = over.map(ScoreCardStep::Finish) + live.filter { card -> card != cards.posted[card.contentUid] }.map(ScoreCardStep::Post)
    val games = cards.games.without(over.mapTo(HashSet(), ScoreCard::contentUid))
    return CoreTurn(state.copy(scoreCards = cards.copy(games = games, posted = posted)), steps + handed)
}

/**
 * This turn with the service's alarm handed on when it changes: at the next followed game's due time, while alarms may be
 * exact. A pending alarm whose time has come is never cancelled, so that a turn at that moment does not swallow it before
 * Android delivers it.
 */
private fun CoreTurn.alarmed(): CoreTurn {
    val cards = state.scoreCards
    val next = cards.games.mapNotNull(::dueAt).filter { due -> due > state.now }.minOrNull().takeIf { state.reminders.exact == true }
    val last = cards.alarmAt
    if (next == last) return this
    val turned = state.copy(scoreCards = cards.copy(alarmAt = next))
    return CoreTurn(turned, if (next != null || (last != null && last > state.now)) steps + ScoreCardStep.AlarmAt(next) else steps)
}

/**
 * The card of the followed [item], through the board and the playing game's hold as its row is, so that it never says
 * more than the listener of the game has heard.
 */
private fun CoreState.card(item: ContentItem): ScoreCard {
    val row = present(item.facts(), now, zone, board, scoresOn = true, hold)
    val key = checkNotNull(row.feedKey) { "A followed game has a feed key: ${item.contentUid}" }
    val away = checkNotNull(row.away) { "A followed game has an opponent: ${item.contentUid}" }
    // A broadcast no longer live is a replay of a game that is over.
    val final = row.status is BroadcastStatus.Final || row.status is BroadcastStatus.Replay
    val missing = !final && now >= key.start && key.isMissing(board, hold)
    val over = final || missing
    val due = now >= key.start - LEAD
    val countsDown = !over && due && row.status is BroadcastStatus.NotStarted && key.start > now
    val reading = if (missing) Reading("Live score not available") else reading(row, key.start)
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

/** What a card says of its game: its [line], the [score] its title gives, if any, and its [chip]. */
private data class Reading(val line: String, val score: GameScore? = null, val chip: String = "")

/** What the card of [row], whose game starts at [start], says. */
private fun CoreState.reading(row: Matchup, start: Instant): Reading = when (val status = row.status) {
    is BroadcastStatus.NotStarted -> Reading(if (start > now) startsWords(start, now.toLocalDateTime(zone).date, zone) else "Not started yet")
    is BroadcastStatus.OnAir -> row.gameScore?.let { score -> inPlay(row, score) } ?: Reading("Waiting for the score")
    is BroadcastStatus.Untimed -> Reading(untimedLabel(status.kind))
    is BroadcastStatus.Final, is BroadcastStatus.Replay -> Reading("Final", row.gameScore ?: row.result())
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
        ScoreState.Final -> Reading("Final", score)
    }
}

private fun CoreState.asOf(score: GameScore, at: Instant): Reading = Reading("as of ${startTime(at, zone)}", score)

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
