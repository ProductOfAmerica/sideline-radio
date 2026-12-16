package app.sideline.radio.golden

import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.Frame
import app.sideline.radio.data.scores.JavaZlibInflater
import app.sideline.radio.data.scores.Recording
import app.sideline.radio.data.scores.ScoreSocket
import app.sideline.radio.data.scores.SocketEvent
import app.sideline.radio.data.scores.SocketStep
import app.sideline.radio.data.scores.after
import app.sideline.radio.data.scores.board
import app.sideline.radio.data.scores.parseFrame
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Instant

// The recorded evening replayed into one connection's board, frame by frame, and Live's rows made again at each change
// of the board, as the core and LiveViewModel do: how many rows each change makes read otherwise.

/** Something that happened to the connection at [at]; [cause] says what, for the text. */
internal data class Happened(val at: Instant, val event: SocketEvent, val cause: String)

/** The board changed at [at], by [cause], and Live listed [rows]. */
internal data class BoardChange(val at: Instant, val cause: String, val rows: List<Matchup>)

/** Live's rows [before] the first event, at [start] with an empty board, then at each change of the board. */
internal data class Replayed(val start: Instant, val before: List<Matchup>, val changes: List<BoardChange>)

/**
 * [recordings], recorded together each on a connection of its own, as one connection that wants all their topics: its
 * first C, then every other frame in the order they came, each topic's checkpoint read once its H and the R frames
 * replayed after it have come. The wanted topics stay as they are throughout.
 */
internal fun evening(recordings: List<Recording>): List<Happened> {
    val came = recordings.flatMap { recording -> recording.arrivals().map { arrival -> Came(recording.topic, arrival.at, arrival.text) } }.sortedBy(Came::at)
    val reads = recordings.associate { recording -> read(recording, came.filter { frame -> frame.topic == recording.topic }) }
    val connected = came.first { frame -> frame.frame is Frame.Connected }
    val frames = came.filter { frame -> frame === connected || frame.frame !is Frame.Connected }
    val start = listOf(Happened(connected.at, SocketEvent.Wanted(recordings.mapTo(mutableSetOf(), Recording::topic)), "topics wanted"), Happened(connected.at, SocketEvent.Opened(connected.at), "opened"))
    return start + frames.flatMap { frame -> listOfNotNull(Happened(frame.at, SocketEvent.Arrived(frame.frame, frame.at), frame.cause()), reads[frame]) }
}

/** [happened] in order, with Live's rows of [items] made again at each change of the board. */
internal fun replayed(happened: List<Happened>, items: List<ContentItem>): Replayed {
    val start = happened.first().at
    var socket = ScoreSocket()
    var board = Board()
    val changes = mutableListOf<BoardChange>()
    for (step in happened) {
        val turn = socket.after(step.event)
        // A topic that lost its place, or a connection dropped, would replay something other than what was recorded.
        check(turn.steps.none { done -> done is SocketStep.Drop || done is SocketStep.Resync }) { "${step.cause} at ${step.at}: ${turn.steps}" }
        socket = turn.socket
        val next = socket.board()
        if (next != board) {
            board = next
            changes += BoardChange(step.at, step.cause, liveRows(items, board, step.at))
        }
    }
    return Replayed(start, liveRows(items, Board(), start), changes)
}

/** Of [rows], those not equal to the row of the same id in [before], in [rows]' order; a row new to the list is one. */
internal fun changed(before: List<Matchup>, rows: List<Matchup>): List<Matchup> {
    val was = before.associateBy(Matchup::id)
    return rows.filter { row -> was[row.id] != row }
}

/** A recorded frame of [topic]'s recording, with the op it was sent as: an R reads as the same frame as a P. */
private class Came(val topic: String, val at: Instant, text: String) {
    val frame: Frame = parseFrame(text, JavaZlibInflater)
    val op: String = Json.parseToJsonElement(text).jsonObject.getValue("op").jsonPrimitive.content

    fun cause(): String = when (val frame = frame) {
        is Frame.Numbered -> "$op ${frame.topic} ${frame.mid}"
        is Frame.Checkpoint -> "$op ${frame.topic} ${frame.mid}"
        is Frame.Connected, is Frame.Subscribed, is Frame.Refused, is Frame.Unsubscribed, Frame.Heartbeat, is Frame.Unreadable -> "$op of $topic's recording"
    }
}

/** [recording]'s checkpoint read, keyed by the frame of [own] (its frames, in order) after which it is: its H, or the last R replayed after it. */
private fun read(recording: Recording, own: List<Came>): Pair<Came, Happened> {
    val atH = own.indexOfFirst { frame -> frame.frame is Frame.Checkpoint }
    val checkpoint = own[atH].frame as Frame.Checkpoint
    val after = own.drop(atH + 1).takeWhile { frame -> frame.op == "R" }.lastOrNull() ?: own[atH]
    return after to Happened(after.at, SocketEvent.CheckpointRead(checkpoint, recording.checkpoint(), after.at), "checkpoint read ${checkpoint.topic} ${checkpoint.mid}")
}
