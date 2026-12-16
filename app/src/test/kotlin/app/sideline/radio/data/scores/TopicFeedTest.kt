package app.sideline.radio.data.scores

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Milwaukee v UIC, in play during the recording.
private const val MILWAUKEE = "s:40~l:41~e:401926871"

/** A topic's feed losing its place, and changes the recordings (ScoreFixtures) do not hold. */
class TopicFeedTest {

    private val frames = scoreboardArrivals().map { arrival -> parseFrame(arrival.text, JavaZlibInflater) }
    private val checkpoint = frames.filterIsInstance<Frame.Checkpoint>().single()
    private val after = frames.dropWhile { it != checkpoint }.drop(1)

    @Test
    fun `a missed message loses the feed`() {
        val missing = after.filterIsInstance<Frame.Patch>().first()

        val ended = after.filter { it != missing }.fold(startAt(checkpoint, scoreboardCheckpoint())) { step, frame -> step.then(frame) }

        assertEquals(FeedStep.Lost("message ${missing.mid + 1} after ${missing.mid - 1}"), ended)
    }

    @Test
    fun `a change that names nothing the feed holds loses it`() {
        val feed = (feedOf(scoreboardCheckpoint()) as FeedRead.Read).feed

        assertEquals(FeedChange.Unappliable("replace s:40~l:41~e:1/status/clock"), feed.applied(listOf(PatchOp(op = PatchKind.Replace, path = "s:40~l:41~e:1/status/clock", value = JsonPrimitive(1)))))
        assertTrue(feed.applied(listOf(PatchOp(op = PatchKind.Replace, path = "$MILWAUKEE/status/nothing", value = JsonPrimitive(1)))) is FeedChange.Unappliable)
        assertTrue(feed.applied(listOf(PatchOp(op = PatchKind.Remove, path = "$MILWAUKEE/competitions/0/competitors/2"))) is FeedChange.Unappliable)
        assertTrue(feed.applied(listOf(PatchOp(op = PatchKind.Move, path = "$MILWAUKEE/status/clock"))) is FeedChange.Unappliable)
    }

    @Test
    fun `a change of a kind not handled, as JSON Patch's test, loses the feed`() {
        val started = startAt(checkpoint, scoreboardCheckpoint()) as FeedStep.Moved
        val next = started.topic.last + 1
        val untested = Frame.Patch(checkpoint.topic, next, decodePatches("""{"ts":1,"~c":0,"pl":[{"op":"test","path":"$MILWAUKEE/status/clock","value":1}]}""", JavaZlibInflater))
        // After one it handles, too.
        val afterReplace = Frame.Patch(
            checkpoint.topic,
            next,
            decodePatches("""{"ts":1,"~c":0,"pl":[{"op":"replace","path":"$MILWAUKEE/status/clock","value":1},{"op":"test","path":"$MILWAUKEE/status/clock","value":1}]}""", JavaZlibInflater),
        )

        assertTrue(started.topic.after(untested) is FeedStep.Lost)
        assertTrue(started.topic.after(afterReplace) is FeedStep.Lost)
    }

    @Test
    fun `add and remove, which the recordings do not hold in a list, insert into one and take from it`() {
        val feed = (feedOf(scoreboardCheckpoint()) as FeedRead.Read).feed
        val competitors = "$MILWAUKEE/competitions/0/competitors"
        val added = buildJsonObject { put(key = "score", value = "0") }

        val changed = (feed.applied(listOf(PatchOp(op = PatchKind.Add, path = "$competitors/0", value = added), PatchOp(op = PatchKind.Remove, path = "$competitors/1"))) as FeedChange.Changed).feed

        val before = checkNotNull(feed.events[MILWAUKEE]).competitors()
        val after = checkNotNull(changed.events[MILWAUKEE]).competitors()
        assertEquals(added, after[0])
        // The first was moved to second by the add, then removed.
        assertEquals(before.drop(1), after.drop(1))
    }

    private fun JsonObject.competitors() = getValue("competitions").jsonArray[0].jsonObject.getValue("competitors").jsonArray
}
