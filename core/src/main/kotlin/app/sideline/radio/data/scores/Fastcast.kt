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
data class PatchOp(val op: String, val path: String, val value: JsonElement = JsonNull, val from: String? = null)

/** What an "R" or "P" payload holds. */
sealed interface Patches {
    data class Ops(val ops: List<PatchOp>) : Patches

    data class Unreadable(val reason: String) : Patches
}

/** [text], one message from the socket, its compressed changes inflated by [zlib]. */
fun parseFrame(text: String, zlib: ZlibInflater): Frame {
    val envelope = try {
        FASTCAST_JSON.decodeFromString<Envelope>(text)
    } catch (e: IllegalArgumentException) {
        // SerializationException is one.
        return Frame.Unreadable("not a message: ${e.message}")
    }
    return when (envelope.op) {
        "C" -> envelope.sid?.let(Frame::Connected) ?: Frame.Unreadable("C without a sid")
        "S" -> envelope.subscription()
        "U" -> envelope.tc?.let(Frame::Unsubscribed) ?: Frame.Unreadable("U without a topic")
        "B" -> Frame.Heartbeat
        "H", "R", "P", "I" -> envelope.topicFrame(zlib)
        else -> Frame.Unreadable("op ${envelope.op}")
    }
}

/**
 * The changes in an "R" or "P" frame's payload, {"ts", "~c", "pl"}, where "~c" says how "pl" holds
 * them: with 0 it is the list itself; with 1 it is that list as JSON text, zlib-compressed, in base64, inflated by [zlib].
 */
fun decodePatches(payload: String, zlib: ZlibInflater): Patches = try {
    val wrapped = FASTCAST_JSON.decodeFromString<Payload>(payload)
    when (wrapped.compressed) {
        0 -> Patches.Ops(FASTCAST_JSON.decodeFromJsonElement(wrapped.pl))
        1 -> Patches.Ops(FASTCAST_JSON.decodeFromString(zlib.inflate(PAYLOAD_BASE64.decode(wrapped.pl.jsonPrimitive.content)).decodeToString()))
        else -> Patches.Unreadable("~c ${wrapped.compressed}")
    }
} catch (e: IllegalArgumentException) {
    // JSON of another shape (SerializationException is one), or not base64.
    Patches.Unreadable("payload: ${e.message}")
} catch (e: IOException) {
    // Not zlib, or cut short.
    Patches.Unreadable("payload: ${e.message}")
}

private fun Envelope.subscription(): Frame {
    val topic = tc
    return when {
        topic == null || rc == null -> Frame.Unreadable("S without a topic or rc")
        rc == OK -> Frame.Subscribed(topic)
        else -> Frame.Refused(topic, reason = "rc $rc: $pl")
    }
}

/** H, R, P and I: a topic's messages, numbered by [Envelope.mid]. */
private fun Envelope.topicFrame(zlib: ZlibInflater): Frame {
    val topic = tc
    val mid = mid
    if (topic == null || mid == null) return Frame.Unreadable("$op without a topic or mid")
    return when {
        // Its payload is "0".
        op == "I" -> Frame.Marker(topic, mid)

        pl == null -> Frame.Unreadable("$op without a payload")

        op == "H" -> Frame.Checkpoint(topic, mid, url = pl)

        else -> Frame.Patch(topic, mid, decodePatches(pl, zlib))
    }
}

@Serializable
private data class Envelope(val op: String, val sid: String? = null, val tc: String? = null, val mid: Long? = null, val pl: String? = null, val rc: Int? = null)

@Serializable
private data class Payload(@SerialName("~c") val compressed: Int, val pl: JsonElement)
