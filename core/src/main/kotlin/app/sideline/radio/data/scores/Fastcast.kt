package app.sideline.radio.data.scores

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import kotlin.io.encoding.Base64

val FASTCAST_JSON = Json { ignoreUnknownKeys = true }

private const val OK = 200

/** A payload's "~c" when its "pl" is the list of changes itself. */
private const val UNCOMPRESSED = 0

/** A payload's "~c" when its "pl" is that list as JSON text, zlib-compressed, in base64. */
private const val COMPRESSED = 1

// Padding optional, as java.util.Base64 read it before this module left the JVM.
private val PAYLOAD_BASE64 = Base64.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)

// ESPN's Fastcast socket, as the owner's trial client reads it and tools/fastcast_capture.py recorded it
// on 2026-12-12. Every message is one JSON object with an "op".

/** One message from the socket. */
sealed interface Frame {
    /** "C", the answer to {"op":"C"}: the session a subscription names. */
    data class Connected(val sid: String) : Frame

    /** "S" with rc 200, the answer to a subscription; the topic's H follows, sent again for a topic already subscribed. */
    data class Subscribed(val topic: String) : Frame

    /** "S" with another rc: no [topic] to follow. A topic that does not exist got rc 404, "No such Topic." (2026-12-12). */
    data class Refused(val topic: String, val reason: String) : Frame

    /** "U", the answer to an unsubscription: nothing more comes for [topic]. */
    data class Unsubscribed(val topic: String) : Frame

    /** "H": the [topic] as of message [mid] is the snapshot at [url]. Its next message is [mid] + 1. */
    data class Checkpoint(val topic: String, val mid: Long, val url: String) : Frame

    /** A message after a topic's checkpoint, numbered one by one per topic (2026-12-12). */
    sealed interface Numbered : Frame {
        val topic: String
        val mid: Long
    }

    /** "R" and "P": [patches], the changes to [topic] its payload holds, message [mid]. R is the replay sent after an H, P what follows it. */
    data class Patch(override val topic: String, override val mid: Long, val patches: Patches) : Numbered

    /** "I": message [mid] changes nothing; the server keeps a checkpoint at it. */
    data class Marker(override val topic: String, override val mid: Long) : Numbered

    /** "B", sent when there is nothing else to send. */
    data object Heartbeat : Frame

    /** Not JSON, an op not listed here, or an op missing what it needs. */
    data class Unreadable(val reason: String) : Frame
}

/** One change inside a topic: [path], and a copy's or a move's [from], start with an event's uid, then keys and indexes inside that event. */
@Serializable
data class PatchOp(val op: PatchKind, val path: String, val value: JsonElement = JsonNull, val from: String? = null)

/**
 * The JSON Patch (RFC 6902) ops the app applies ([Feed.applied]). A payload holding another, "test" among them, does not
 * decode, so its topic loses its place, as one that cannot be applied does.
 */
@Serializable
enum class PatchKind {
    @SerialName("add")
    Add,

    @SerialName("remove")
    Remove,

    @SerialName("replace")
    Replace,

    @SerialName("copy")
    Copy,

    @SerialName("move")
    Move,
}

/** What the app asks of a topic ([message]). The server answers each with a frame of the same op. */
internal enum class TopicOp(val wire: String) {
    /** Follow the topic: its checkpoint and changes come. */
    Subscribe("S"),

    /** Stop following it: nothing more comes for it. */
    Unsubscribe("U"),
}

/** What an "R" or "P" payload holds. */
sealed interface Patches {
    data class Ops(val ops: List<PatchOp>) : Patches

    data class Unreadable(val reason: String) : Patches
}

/** [text], one message from the socket, its compressed changes inflated by [zlib]. */
fun parseFrame(text: String, zlib: ZlibInflater): Frame {
    val envelope = try {
        FASTCAST_JSON.decodeFromString<Envelope>(text)
    } catch (exception: IllegalArgumentException) {
        // SerializationException is one.
        return Frame.Unreadable("not a message: ${exception.message}")
    }
    return when (envelope.operation) {
        ServerOp.Connected.wire -> envelope.sessionId?.let(Frame::Connected) ?: Frame.Unreadable("C without a sid")
        TopicOp.Subscribe.wire -> envelope.subscription()
        TopicOp.Unsubscribe.wire -> envelope.topic?.let(Frame::Unsubscribed) ?: Frame.Unreadable("U without a topic")
        ServerOp.Heartbeat.wire -> Frame.Heartbeat
        ServerOp.Checkpoint.wire, ServerOp.Replay.wire, ServerOp.Patch.wire, ServerOp.Marker.wire -> envelope.topicFrame(zlib)
        else -> Frame.Unreadable("op ${envelope.operation}")
    }
}

/**
 * The changes in an "R" or "P" frame's payload, {"ts", "~c", "pl"}, where "~c" says how "pl" holds them: [UNCOMPRESSED],
 * or [COMPRESSED], which [zlib] inflates.
 */
fun decodePatches(payload: String, zlib: ZlibInflater): Patches = try {
    val wrapped = FASTCAST_JSON.decodeFromString<Payload>(payload)
    when (wrapped.compressed) {
        UNCOMPRESSED -> Patches.Ops(FASTCAST_JSON.decodeFromJsonElement(wrapped.changes))
        COMPRESSED -> Patches.Ops(FASTCAST_JSON.decodeFromString(zlib.inflate(PAYLOAD_BASE64.decode(wrapped.changes.jsonPrimitive.content)).decodeToString()))
        else -> Patches.Unreadable("~c ${wrapped.compressed}")
    }
} catch (exception: IllegalArgumentException) {
    // JSON of another shape (SerializationException is one), or not base64.
    Patches.Unreadable("payload: ${exception.message}")
} catch (exception: IOException) {
    // Not zlib, or cut short.
    Patches.Unreadable("payload: ${exception.message}")
}

private fun Envelope.subscription(): Frame {
    val topic = topic
    return when {
        topic == null || returnCode == null -> Frame.Unreadable("S without a topic or rc")
        returnCode == OK -> Frame.Subscribed(topic)
        else -> Frame.Refused(topic, reason = "rc $returnCode: $payload")
    }
}

/** H, R, P and I: a topic's messages, numbered by [Envelope.messageId]. */
private fun Envelope.topicFrame(zlib: ZlibInflater): Frame {
    val topic = topic
    val mid = messageId
    if (topic == null || mid == null) return Frame.Unreadable("$operation without a topic or mid")
    return when {
        // Its payload is "0".
        operation == ServerOp.Marker.wire -> Frame.Marker(topic, mid)

        payload == null -> Frame.Unreadable("$operation without a payload")

        operation == ServerOp.Checkpoint.wire -> Frame.Checkpoint(topic, mid, url = payload)

        else -> Frame.Patch(topic, mid, decodePatches(payload, zlib))
    }
}

/** One message as the socket sends it: the names on the wire are in each [SerialName]. */
@Serializable
private data class Envelope(
    @SerialName("op") val operation: String,
    @SerialName("sid") val sessionId: String? = null,
    @SerialName("tc") val topic: String? = null,
    @SerialName("mid") val messageId: Long? = null,
    @SerialName("pl") val payload: String? = null,
    @SerialName("rc") val returnCode: Int? = null,
)

@Serializable
private data class Payload(@SerialName("~c") val compressed: Int, @SerialName("pl") val changes: JsonElement)

/** What the server sends that is not an answer to a [TopicOp] alone. */
private enum class ServerOp(val wire: String) {
    /** The answer to the connection's first message. */
    Connected("C"),

    /** Sent when there is nothing else to send. */
    Heartbeat("B"),

    /** A topic's checkpoint. */
    Checkpoint("H"),

    /** The replay sent after a checkpoint. */
    Replay("R"),

    /** A change after the replay. */
    Patch("P"),

    /** A message that changes nothing. */
    Marker("I"),
}
