package app.sideline.radio.data.scores

import kotlinx.datetime.LocalDate
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.format.DateTimeComponents
import kotlinx.datetime.format.char
import kotlinx.datetime.format.optional
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Instant

// ISO 8601 with a zone offset whose seconds may be left out, as java.time's OffsetDateTime.parse took it.
private val SCOREBOARD_DATE = DateTimeComponents.Format {
    date(LocalDate.Formats.ISO)
    char('T')
    hour()
    char(':')
    minute()
    optional {
        char(':')
        second()
        optional {
            char('.')
            secondFraction(minLength = 1, maxLength = 9)
        }
    }
    offset(UtcOffset.Formats.ISO)
}

/**
 * A topic's events as its snapshot holds them, by uid, each kept as the JSON sent: a change may touch any
 * field. A scoreboard topic's snapshot is the dated scoreboard's {"leagues", "groups", "events", ...}, its uids "s:40~l:41~e:401920313".
 */
data class Feed(val events: Map<String, JsonObject>)

/** A checkpoint, read. */
sealed interface FeedRead {
    data class Read(val feed: Feed) : FeedRead

    data class Unreadable(val reason: String) : FeedRead
}

/** A feed after changes. */
sealed interface FeedChange {
    data class Changed(val feed: Feed) : FeedChange

    /** A change names something the feed does not hold, or is of a kind not handled. Nothing after it can be trusted. */
    data class Unappliable(val reason: String) : FeedChange
}

/** Where a game is, by ESPN's status.type.state; [Post] only when its status is also completed ([Feed.read]). */
@Serializable
enum class Phase { Pre, In, Post }

/** One game as the feed has it. [teams] in the feed's order, which is not home and away. */
data class FeedEvent(val uid: String, val start: Instant, val phase: Phase, val shortDetail: String, val teams: List<FeedTeam>)

/**
 * [id] is ESPN's team id, [location] its place without the nickname ("Georgia Tech"), each in every team of every
 * checkpoint and dated scoreboard of the six followed or measured sports kept on 2026-12-12 and 13. [shortDisplayName]
 * and [abbreviation] are ESPN's short names for it ("IU Indy", "IUIN" for IU Indianapolis), in every team of the 258
 * whole checkpoints of the followed topics recorded by 2026-12-13 03:52Z and of the dated scoreboards of 2026-12-03 to
 * 12. Before the game [score] is "0".
 */
@Serializable
data class FeedTeam(val id: String, val location: String, val shortDisplayName: String, val abbreviation: String, val score: String)

/** The feed's games, read. */
sealed interface EventsRead {
    data class Read(val events: List<FeedEvent>) : EventsRead

    data class Unreadable(val reason: String) : EventsRead
}

/** [snapshot], the body at a checkpoint's URL. */
fun feedOf(snapshot: String): FeedRead = try {
    val events = FASTCAST_JSON.parseToJsonElement(snapshot).jsonObject.getValue("events").jsonArray.map { it.jsonObject }
    FeedRead.Read(Feed(events.associateBy { it.getValue("uid").jsonPrimitive.content }))
} catch (e: IllegalArgumentException) {
    // Not JSON, or not of this shape (SerializationException is one).
    FeedRead.Unreadable("checkpoint: ${e.message}")
} catch (e: NoSuchElementException) {
    FeedRead.Unreadable("checkpoint without ${e.message}")
}

/**
 * [ops] applied in order, as JSON Patch (RFC 6902) applies "add", "replace", "remove", "copy" and "move" to an
 * object of the events by uid. Its paths are not escaped as RFC 6901 asks, since a uid holds "~": "/" alone splits them.
 */
fun Feed.applied(ops: List<PatchOp>): FeedChange {
    // The events are copied once for all the ops, each op replacing only the event its path begins with: copying every
    // event for each op was most of what a scoreboard topic's message cost (on the JVM, over a recording of 2026-12-12).
    val changed = LinkedHashMap(events)
    for (op in ops) if (!changed.change(op)) return FeedChange.Unappliable("${op.op} ${op.path}")
    return FeedChange.Changed(Feed(changed))
}

/**
 * Each game's start, phase, short detail and teams, which a scoreboard topic's event holds in its one
 * competition. One that cannot be read makes the whole feed unreadable: its format changed. A game the feed
 * has over but not completed is left out, as if the feed did not hold it ([toEvent]).
 *
 * [readBefore] is what this gave for [before], a feed this one came from by [applied]. A game whose JSON is
 * still the object it was there, as [applied] leaves every event a change does not touch, is taken from it
 * rather than read again: reading every game took about four fifths of a scoreboard topic message's time
 * (on the JVM, over a recording of 2026-12-12).
 */
fun Feed.read(before: Feed = Feed(emptyMap()), readBefore: List<FeedEvent> = emptyList()): EventsRead = try {
    val known = readBefore.associateBy(FeedEvent::uid)
    EventsRead.Read(
        events.mapNotNull { (uid, event) ->
            known[uid]?.takeIf { before.events[uid] === event } ?: FASTCAST_JSON.decodeFromJsonElement<ScoreboardEventJson>(event).toEvent()
        },
    )
} catch (e: UnreadableDate) {
    EventsRead.Unreadable("event date: ${e.message}")
} catch (e: IllegalArgumentException) {
    // SerializationException is one, as is a state not listed.
    EventsRead.Unreadable("event: ${e.message}")
}

/** [op] applied to these events, by uid; false when it cannot be, which leaves them part changed. */
private fun MutableMap<String, JsonObject>.change(op: PatchOp): Boolean {
    val from = op.from?.split('/')
    val at = { path: List<String> -> JsonObject(this).at(path) }
    return when (op.op) {
        // RFC 6902, 4.5: an "add" of the value at "from".
        "copy" -> from?.let(at)?.let { value -> changed("add", op.path.split('/'), value) } == true

        // RFC 6902, 4.4: a "remove" at "from", then an "add" of the value it removed.
        "move" -> from?.let(at)?.let { value -> changed("remove", from, value) && changed("add", op.path.split('/'), value) } == true

        else -> changed(op.op, op.path.split('/'), op.value)
    }
}

/** As [patched] on the events as one object, in place: [path]'s first step is an event's uid, and only that event changes. */
private fun MutableMap<String, JsonObject>.changed(op: String, path: List<String>, value: JsonElement): Boolean {
    val uid = path.first()
    val rest = path.drop(1)
    if (rest.isEmpty() && op == "remove") return remove(uid) != null
    val event = when {
        rest.isNotEmpty() -> get(uid)?.patched(op, rest, value)

        // Adds the event, or replaces the one there.
        op == "add" || (op == "replace" && uid in this) -> value

        else -> null
    }
    // Each event is an object.
    if (event is JsonObject) put(uid, event)
    return event is JsonObject
}

/** The element at [path] inside this one, or null when there is none. */
private fun JsonElement.at(path: List<String>): JsonElement? = path.fold<String, JsonElement?>(this) { element, step ->
    when (element) {
        is JsonObject -> element[step]
        is JsonArray -> step.toIntOrNull()?.let(element::getOrNull)
        else -> null
    }
}

/** This element after [op] with [value] at [path], or null when [path] does not lead where [op] can act. */
private fun JsonElement.patched(op: String, path: List<String>, value: JsonElement): JsonElement? {
    val step = path.first()
    val rest = path.drop(1)
    return when (this) {
        is JsonObject -> if (rest.isEmpty()) {
            memberPatched(op, step, value)
        } else {
            get(step)?.patched(op, rest, value)?.let { changed -> JsonObject(this + (step to changed)) }
        }

        is JsonArray -> if (rest.isEmpty()) {
            elementPatched(op, step, value)
        } else {
            step.toIntOrNull()?.takeIf { it in indices }?.let { index -> get(index).patched(op, rest, value)?.let { changed -> JsonArray(toMutableList().apply { set(index, changed) }) } }
        }

        // A primitive (null among them) holds nothing. Its subclasses are not all public, so this cannot name them.
        else -> null
    }
}

private fun JsonObject.memberPatched(op: String, key: String, value: JsonElement): JsonObject? = when {
    // Adds the member, or replaces the one there.
    op == "add" || (op == "replace" && key in this) -> JsonObject(this + (key to value))

    op == "remove" && key in this -> JsonObject(this - key)

    else -> null
}

private fun JsonArray.elementPatched(op: String, step: String, value: JsonElement): JsonArray? {
    // "-" is past the last element, where "add" appends.
    val index = if (step == "-") size else step.toIntOrNull()
    return when {
        index == null -> null
        op == "add" && index in 0..size -> JsonArray(toMutableList().apply { add(index, value) })
        op == "replace" && index in indices -> JsonArray(toMutableList().apply { set(index, value) })
        op == "remove" && index in indices -> JsonArray(toMutableList().apply { removeAt(index) })
        else -> null
    }
}

/** An event's date that cannot be read, kept apart from the rest of what makes an event unreadable so that [read] names it. */
private class UnreadableDate(message: String?, cause: Throwable) : IllegalArgumentException(message, cause)

/**
 * The game, or null for one the feed has over ("post") but not completed: a game called off, which ESPN's dated
 * scoreboards of 2020-12-05, 2020-12-12 and 2021-01-16 give as STATUS_CANCELED or STATUS_POSTPONED, "post",
 * not completed, scored 0 to 0 (all 72 such games; read 2026-12-13). Nothing in it is a score to show.
 */
private fun ScoreboardEventJson.toEvent(): FeedEvent? {
    require(competitions.size == 1) { "${competitions.size} competitions in $uid" }
    val phase = when (status.type.state) {
        "pre" -> Phase.Pre
        "in" -> Phase.In
        "post" -> if (status.type.completed) Phase.Post else return null
        else -> throw IllegalArgumentException("state ${status.type.state} of $uid")
    }
    return FeedEvent(
        uid = uid,
        // A scoreboard topic writes no seconds ("2026-12-12T17:00Z"), which Instant.parse does not take: see FeedDatesTest.
        start = try {
            SCOREBOARD_DATE.parse(date).toInstantUsingOffset()
        } catch (e: IllegalArgumentException) {
            throw UnreadableDate(e.message, e)
        },
        phase = phase,
        shortDetail = status.type.shortDetail,
        teams = competitions.single().competitors.map { FeedTeam(id = it.team.id, location = it.team.location, shortDisplayName = it.team.shortDisplayName, abbreviation = it.team.abbreviation, score = it.score) },
    )
}

// Only what is read; the snapshots carry more (links, logos, groups, leaders, odds).

@Serializable
private data class ScoreboardEventJson(val uid: String, val date: String, val status: StatusJson, val competitions: List<CompetitionJson>)

@Serializable
private data class CompetitionJson(val competitors: List<ScoreboardCompetitorJson>)

@Serializable
private data class ScoreboardCompetitorJson(val team: TeamJson, val score: String)

@Serializable
private data class TeamJson(val id: String, val location: String, val shortDisplayName: String, val abbreviation: String)

@Serializable
private data class StatusJson(val type: StatusTypeJson)

@Serializable
private data class StatusTypeJson(val state: String, val completed: Boolean, val shortDetail: String)
