package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.facts
import app.sideline.radio.rules.map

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
    val cards = state.scoreCards
    val switches = state.choices.switches?.takeIf { state.snapshot != null } ?: return this
    if (cards.games.isEmpty() && cards.alarmAt == null) return this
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
    // A card is made from the feed's key and two teams; a show, or a game with no clock time, has none.
    val facts = item.facts()
    if (facts.feedKey == null || facts.away == null) return this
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
    val pending = last != null && last > state.now
    return CoreTurn(turned, if (next != null || pending) steps + ScoreCardStep.AlarmAt(next) else steps)
}
