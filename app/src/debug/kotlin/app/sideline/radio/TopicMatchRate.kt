package app.sideline.radio

import app.sideline.radio.data.Matchup
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedEvent
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.matchIn
import app.sideline.radio.data.scores.topicsOf
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** Of the broadcasts keyed for [topic]'s sport, how many find their game in it, and the names of those that do not. [state] is how the topic stands. */
data class TopicMatchRate(val topic: String, val state: String, val matched: Int, val keyed: Int, val unmatched: List<String>)

/**
 * For each topic on the [board], of the [rows] with a key for its sport whose game starts on [day] in [zone], those
 * whose game the topic holds now (current) or held last (stale). Of a sport with two topics each counts its own, and
 * an unmatched name says which of the sport's other topics on the board holds its game.
 */
fun matchRates(rows: List<Matchup>, board: Board, day: LocalDate, zone: TimeZone): List<TopicMatchRate> = board.topics.map { (topic, state) ->
    val keyed = rows.mapNotNull { row -> row.feedKey?.takeIf { key -> topic in topicsOf(key.sport) && key.start.toLocalDateTime(zone).date == day }?.let { key -> row.id to key } }
    val unmatched = keyed.filter { (_, key) -> key.matchIn(state.held()) == null }
    TopicMatchRate(
        topic = topic,
        state = when (state) {
            is TopicState.Current -> "current"
            is TopicState.Stale -> "stale, last current at ${state.last.at}"
            TopicState.Waiting -> "waiting"
            is TopicState.Missing -> "refused: ${state.reason}"
        },
        matched = keyed.size - unmatched.size,
        keyed = keyed.size,
        unmatched = unmatched.map { (id, key) ->
            val elsewhere = topicsOf(key.sport).filter { other -> other != topic && key.matchIn(board.topics[other]?.held().orEmpty()) != null }
            "${key.home} v ${key.away} ($id, ${key.start})" + elsewhere.joinToString(separator = "") { other -> ", on $other" }
        },
    )
}

/** The games a topic holds now, or held last when it is stale. */
private fun TopicState.held(): List<FeedEvent> = when (this) {
    is TopicState.Current -> events
    is TopicState.Stale -> last.events
    TopicState.Waiting, is TopicState.Missing -> emptyList()
}
