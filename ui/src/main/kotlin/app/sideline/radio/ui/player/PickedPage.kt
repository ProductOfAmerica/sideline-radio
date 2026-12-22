package app.sideline.radio.ui.player

import app.sideline.radio.core.CoreState
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.Picked
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.Side
import app.sideline.radio.data.present

// What a play intent's facts say of what plays before anything is fetched for it: the teams the card and the page draw
// from their first frame.

/** Whether this pick's game holds [id]: the item itself, its row, or a crew of it. */
internal fun Picked.covers(id: String?): Boolean = id != null && (item.id == id || facts.id == id || facts.crews.any { crew -> crew.id == id })

/**
 * The pick that describes what is loaded: [last] while it has teams and covers the item (another crew of a game keeps
 * the order its teams were shown in), else the state's own for the item, else [last] for that item. [last] as it was
 * while nothing is loaded, for the card that is leaving.
 */
internal fun CoreState.loadedPick(last: Picked?): Picked? {
    val id = playing.item?.id ?: return last
    if (last != null && last.facts.away != null && last.covers(id)) return last
    return picked?.takeIf { pick -> pick.item.id == id } ?: last?.takeIf { pick -> pick.item.id == id }
}

/** The page from what the pick knows, until the record comes: null for a show, an episode, or a pick with no teams. */
internal fun CoreState.pickedPage(pick: Picked?): PlayerPageState.Loaded? {
    val id = playing.item?.id ?: return null
    val facts = pick?.takeIf { it.covers(id) }?.facts?.takeIf { it.away != null } ?: return null
    // By the rule a fetched record is shown by, so it is never ahead of what the listener hears.
    val row = present(facts, now, zone, board, scoresOn = choices.switches?.scores == true, hold)
    return PlayerPageState.Loaded(id, PlayerDetails.Broadcast(row), crewOrder(row))
}

/** The id whose record the page fetches for [id]: the pick's row's while [id] is a crew of it, so the teams keep their sides. */
internal fun Picked?.recordId(id: String): String = this?.facts?.takeIf { facts -> facts.away != null && facts.crews.any { crew -> crew.id == id } }?.id ?: id

/** The teams of what [player] plays as what named them first has them: [pick]'s two sides, else a replay's in the listening history. */
internal fun namedTeams(pick: Picked?, player: NowPlaying): List<Side> {
    val facts = pick?.takeIf { it.covers(player.id) }?.facts
    val away = facts?.away
    if (facts != null && away != null) return listOf(facts.home, away)
    val replay = player.item?.description as? ListenedItem.Replay ?: return emptyList()
    return listOfNotNull(replay.home, replay.away).map { team -> Side(name = team.name, logoUrl = team.logoUrl, score = null) }
}
