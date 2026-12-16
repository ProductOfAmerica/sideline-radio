package app.sideline.radio.data.scores

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val KINDS = mapOf(
    "C" to Frame.Connected::class,
    "S" to Frame.Subscribed::class,
    "H" to Frame.Checkpoint::class,
    "R" to Frame.Patch::class,
    "P" to Frame.Patch::class,
    "B" to Frame.Heartbeat::class,
    "I" to Frame.Marker::class,
)

/** The socket's messages as recorded (ScoreFixtures), read. */
class FastcastTest {

    private val frames = scoreboardArrivals().map(Arrival::text)
    private val parsed = frames.map(::parse)

    // Each R and P with the text it came as.
    private val patches = frames.zip(parsed).mapNotNull { (text, frame) -> (frame as? Frame.Patch)?.let { patch -> patch to text } }

    @Test
    fun `every recorded message reads as the frame of its op`() {
        // The hockey recording has the B frames the men's basketball one lacks.
        val recorded = frames + hockeyArrivals().map(Arrival::text)
        val ops = recorded.map { FASTCAST_JSON.parseToJsonElement(it).jsonObject.getValue("op").jsonPrimitive.content }

        assertEquals(ops.map(KINDS::getValue), recorded.map { parse(it)::class })
        // Every op the socket sent then.
        assertEquals(KINDS.keys, ops.toSet())
    }

    @Test
    fun `the session, subscription, checkpoint and marker carry what the next step needs`() {
        assertEquals(Frame.Connected("2d00b52b3d154fae93921071db6d2c27"), parsed[0])
        assertEquals(Frame.Subscribed(SCOREBOARD_TOPIC), parsed[1])
        assertEquals(
            Frame.Checkpoint(SCOREBOARD_TOPIC, mid = 41779079, url = "https://fcast.espncdn.com/FastcastService/pubsub/profiles/12000/topic/$SCOREBOARD_TOPIC/message/41779079/checkpoint"),
            parsed[2],
        )
        assertEquals(Frame.Marker(SCOREBOARD_TOPIC, mid = 41779268), parsed.last())
        // Numbered one by one from the checkpoint to the marker, markers among them.
        assertEquals((41779079L..41779268L).toList(), parsed.mapNotNull(::midOf))
    }

    @Test
    fun `the answers to a subscription the server refuses and to an unsubscription read as such`() {
        // As the socket answered both on 2026-12-12, the session id left out.
        assertEquals(
            Frame.Refused("picker-basketball-mens-college-basketball-999", reason = """rc 404: {"error": "No such Topic."}"""),
            parse("""{"rc":404,"tc":"picker-basketball-mens-college-basketball-999","op":"S","pl":"{\"error\": \"No such Topic.\"}"}"""),
        )
        assertEquals(Frame.Unsubscribed(SCOREBOARD_TOPIC), parse("""{"rc":200,"op":"U","tc":"$SCOREBOARD_TOPIC"}"""))
        // A subscription already held is answered 200 with a note, then its H.
        assertEquals(Frame.Subscribed(SCOREBOARD_TOPIC), parse("""{"rc":200,"op":"S","tc":"$SCOREBOARD_TOPIC","pl":"{\"info\": \"This session is already subscribed to topic $SCOREBOARD_TOPIC.\"}"}"""))
    }

    @Test
    fun `a message that is not one the socket sends is unreadable`() {
        assertTrue(parse("not json") is Frame.Unreadable)
        assertTrue(parse("""{"op":"X"}""") is Frame.Unreadable)
        assertTrue(parse("""{"op":"H","mid":1,"tc":"$SCOREBOARD_TOPIC"}""") is Frame.Unreadable)
        assertTrue(parse("""{"op":"C","rc":200}""") is Frame.Unreadable)
        assertTrue(parse("""{"op":"S","tc":"$SCOREBOARD_TOPIC"}""") is Frame.Unreadable)
    }

    @Test
    fun `every recorded payload reads, in both encodings, and holds replace, add, remove and copy`() {
        assertEquals(setOf("0", "1"), patches.map { (_, text) -> encoding(text) }.toSet())
        val ops = patches.flatMap { (patch, _) -> (patch.patches as Patches.Ops).ops }
        assertEquals(setOf(PatchKind.Replace, PatchKind.Add, PatchKind.Remove, PatchKind.Copy), ops.map(PatchOp::op).toSet())
    }

    @Test
    fun `a compressed payload reads as its changes`() {
        val patch = patches.first { (_, text) -> encoding(text) == "1" }.first

        // Milwaukee v UIC.
        val event = "s:40~l:41~e:401926871"
        assertEquals(41779080, patch.mid)
        assertEquals(
            Patches.Ops(
                listOf("$event/competitions/0/status", "$event/status").flatMap { status ->
                    listOf(
                        PatchOp(op = PatchKind.Replace, path = "$status/clock", value = JsonPrimitive(542)),
                        PatchOp(op = PatchKind.Replace, path = "$status/displayClock", value = JsonPrimitive("9:02")),
                        PatchOp(op = PatchKind.Replace, path = "$status/type/detail", value = JsonPrimitive("9:02 - 1st Half")),
                        PatchOp(op = PatchKind.Replace, path = "$status/type/shortDetail", value = JsonPrimitive("9:02 - 1st")),
                    )
                },
            ),
            patch.patches,
        )
    }

    @Test
    fun `an uncompressed payload reads as its changes`() {
        val patch = patches.first { (_, text) -> encoding(text) == "0" }.first

        assertEquals(41779110, patch.mid)
        assertEquals(
            Patches.Ops(listOf(PatchOp(op = PatchKind.Replace, path = "s:40~l:41~e:401911050/competitions/0/competitors/1/leaders/3/leaders/0/value", value = JsonPrimitive(25.600000381469727)))),
            patch.patches,
        )
    }

    @Test
    fun `a payload of another encoding or not of this shape is unreadable`() {
        assertTrue(decodePatches("""{"ts":1,"~c":2,"pl":"x"}""", JavaZlibInflater) is Patches.Unreadable)
        assertTrue(decodePatches("""{"ts":1,"~c":1,"pl":"not base64!"}""", JavaZlibInflater) is Patches.Unreadable)
        // Base64, but not zlib.
        assertTrue(decodePatches("""{"ts":1,"~c":1,"pl":"aGVsbG8="}""", JavaZlibInflater) is Patches.Unreadable)
        assertTrue(decodePatches("""{"ts":1,"~c":0,"pl":{"op":"replace"}}""", JavaZlibInflater) is Patches.Unreadable)
        // A recorded compressed payload cut short.
        val compressed = patches.first { (_, text) -> encoding(text) == "1" }.second
        val cut = FASTCAST_JSON.parseToJsonElement(payloadOf(compressed)).jsonObject.getValue("pl").jsonPrimitive.content.let { base64 -> base64.take(base64.length / 2) }
        assertTrue(decodePatches("""{"ts":1,"~c":1,"pl":"$cut"}""", JavaZlibInflater) is Patches.Unreadable)
    }

    private fun parse(text: String): Frame = parseFrame(text, JavaZlibInflater)

    private fun payloadOf(text: String): String = FASTCAST_JSON.parseToJsonElement(text).jsonObject.getValue("pl").jsonPrimitive.content

    /** The payload's "~c", read apart from the code under test. */
    private fun encoding(text: String): String = FASTCAST_JSON.parseToJsonElement(payloadOf(text)).jsonObject.getValue("~c").jsonPrimitive.content

    private fun midOf(frame: Frame): Long? = when (frame) {
        is Frame.Checkpoint -> frame.mid
        is Frame.Patch -> frame.mid
        is Frame.Marker -> frame.mid
        is Frame.Connected, is Frame.Subscribed, is Frame.Refused, is Frame.Unsubscribed, Frame.Heartbeat, is Frame.Unreadable -> null
    }
}
