package app.sideline.radio.data.scores

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

private const val MILWAUKEE = "s:40~l:41~e:401926871"
private const val WESTERN_KENTUCKY = "s:40~l:41~e:401919025"

/** The scoreboard topic's snapshot through the feed, reducer and read (ScoreFixtures). */
class ScoreboardTopicTest {

    private val frames = scoreboardArrivals().map { arrival -> parseFrame(arrival.text, JavaZlibInflater) }
    private val checkpoint = frames.filterIsInstance<Frame.Checkpoint>().single()
    private val after = frames.dropWhile { it != checkpoint }.drop(1)

    @Test
    fun `the recorded changes, adds, removes and a copy among them, on the recorded checkpoint make the checkpoint kept at the marker`() {
        val ops = after.filterIsInstance<Frame.Patch>().flatMap { patch -> (patch.patches as Patches.Ops).ops }
        assertEquals(setOf(PatchKind.Replace, PatchKind.Add, PatchKind.Remove, PatchKind.Copy), ops.map(PatchOp::op).toSet())

        val ended = after.fold(startAt(checkpoint, scoreboardCheckpoint())) { step, frame -> step.then(frame) } as FeedStep.Moved

        assertEquals(41779268, ended.topic.last)
        assertEquals((feedOf(scoreboardEndCheckpoint()) as FeedRead.Read).feed.byValue(), ended.topic.feed.byValue())
    }

    @Test
    fun `each topic's recording, its frames on its first checkpoint, makes the checkpoint kept at its last marker, every game read`() {
        for (recording in RECORDINGS) {
            val frames = recording.arrivals().map { arrival -> parseFrame(arrival.text, JavaZlibInflater) }
            val first = frames.filterIsInstance<Frame.Checkpoint>().single()
            val followed = frames.drop(frames.indexOf(first) + 1).filterIsInstance<Frame.Numbered>()
            assertTrue(recording.topic, followed.all { frame -> frame.topic == recording.topic })

            val ended = followed.fold(startAt(first, recording.checkpoint())) { step, frame -> step.then(frame) }

            assertTrue("${recording.topic}: $ended", ended is FeedStep.Moved)
            val topic = (ended as FeedStep.Moved).topic
            assertEquals(recording.topic, (followed.last() as Frame.Marker).mid, topic.last)
            assertEquals(recording.topic, (feedOf(recording.endCheckpoint()) as FeedRead.Read).feed.byValue(), topic.feed.byValue())
            assertEquals(recording.topic, eventsOf(recording.endCheckpoint()).size, (topic.feed.read() as EventsRead.Read).events.size)
        }
    }

    @Test
    fun `the scoreboard topic's games read with their start, phase, short detail and teams`() {
        val games = eventsOf(scoreboardEndCheckpoint())

        assertEquals(
            FeedEvent(
                uid = MILWAUKEE,
                // Written with no seconds: "2026-12-12T20:00Z".
                start = Instant.parse("2026-12-12T20:00:00Z"),
                phase = Phase.In,
                shortDetail = "7:43 - 1st",
                teams = listOf(FeedTeam(id = "270", location = "Milwaukee", shortDisplayName = "Milwaukee", abbreviation = "MILW", score = "25"), FeedTeam(id = "82", location = "UIC", shortDisplayName = "UIC", abbreviation = "UIC", score = "17")),
            ),
            games.single { it.uid == MILWAUKEE },
        )
        // Before the game its scores are "0".
        val westernKentucky = games.single { it.uid == WESTERN_KENTUCKY }
        assertEquals(Phase.Pre, westernKentucky.phase)
        assertEquals(listOf("0", "0"), westernKentucky.teams.map(FeedTeam::score))
    }

    @Test
    fun `after each recorded message, the games read again are those it changed, and the games read are all of them read afresh`() {
        var feed = (startAt(checkpoint, scoreboardCheckpoint()) as FeedStep.Moved).topic
        var games = (feed.feed.read() as EventsRead.Read).events
        val unchangedSeen = mutableSetOf<Boolean>()

        for (frame in after.filterIsInstance<Frame.Numbered>()) {
            val next = (feed.after(frame) as FeedStep.Moved).topic
            // An I frame changes no game.
            if (frame !is Frame.Patch) {
                feed = next
                continue
            }
            games = assertReadAgain(feed, next, games, unchangedSeen)
            feed = next
        }
        // Games both changed and left alone.
        assertEquals(setOf(true, false), unchangedSeen)
    }

    @Test
    fun `a copy adds the value found at its from, and one from nothing cannot be applied`() {
        val feed = (feedOf(scoreboardCheckpoint()) as FeedRead.Read).feed
        val status = "$MILWAUKEE/status"

        val copied = (feed.applied(listOf(PatchOp(op = PatchKind.Copy, path = "$MILWAUKEE/copied", from = status))) as FeedChange.Changed).feed

        assertEquals(checkNotNull(feed.events[MILWAUKEE]).getValue("status"), checkNotNull(copied.events[MILWAUKEE]).getValue("copied"))
        assertEquals(FeedChange.Unappliable("copy $MILWAUKEE/copied"), feed.applied(listOf(PatchOp(op = PatchKind.Copy, path = "$MILWAUKEE/copied", from = "$MILWAUKEE/nothing"))))
        assertEquals(FeedChange.Unappliable("copy $MILWAUKEE/copied"), feed.applied(listOf(PatchOp(op = PatchKind.Copy, path = "$MILWAUKEE/copied"))))
    }

    @Test
    fun `the recorded move at a game's final, and the changes after it, on the feed before it make the checkpoint kept at the next marker`() {
        val frames = moveArrivals().map { arrival -> parseFrame(arrival.text, JavaZlibInflater) as Frame.Numbered }
        val first = frames.first() as Frame.Patch
        assertEquals(listOf(PatchKind.Move), (first.patches as Patches.Ops).ops.map(PatchOp::op).filter { it == PatchKind.Move })
        val start = startAt(Frame.Checkpoint(SCOREBOARD_TOPIC, mid = first.mid - 1, url = "recorded"), moveCheckpoint())

        val ended = frames.fold(start) { step, frame -> step.then(frame) }

        assertTrue("$ended", ended is FeedStep.Moved)
        assertEquals(41783685, (ended as FeedStep.Moved).topic.last)
        assertEquals((feedOf(moveEndCheckpoint()) as FeedRead.Read).feed.byValue(), ended.topic.feed.byValue())
    }

    @Test
    fun `a move takes the element at its from away and adds it at its path, and one from nothing cannot be applied`() {
        val feed = (feedOf(scoreboardCheckpoint()) as FeedRead.Read).feed
        val status = "$MILWAUKEE/status"

        val moved = (feed.applied(listOf(PatchOp(op = PatchKind.Move, path = "$MILWAUKEE/moved", from = status))) as FeedChange.Changed).feed

        val before = checkNotNull(feed.events[MILWAUKEE])
        val after = checkNotNull(moved.events[MILWAUKEE])
        assertEquals(before.getValue("status"), after.getValue("moved"))
        assertTrue("status" !in after)
        assertEquals(FeedChange.Unappliable("move $MILWAUKEE/moved"), feed.applied(listOf(PatchOp(op = PatchKind.Move, path = "$MILWAUKEE/moved", from = "$MILWAUKEE/nothing"))))
        assertEquals(FeedChange.Unappliable("move $MILWAUKEE/moved"), feed.applied(listOf(PatchOp(op = PatchKind.Move, path = "$MILWAUKEE/moved"))))
    }

    @Test
    fun `an event with no competitions, or with more than one, makes the feed unreadable`() {
        val feed = (feedOf(scoreboardCheckpoint()) as FeedRead.Read).feed
        val milwaukee = checkNotNull(feed.events[MILWAUKEE])
        val withoutTeams = JsonObject(milwaukee - "competitions")
        val twoGames = JsonObject(milwaukee + ("competitions" to JsonArray(milwaukee.getValue("competitions").jsonArray + milwaukee.getValue("competitions").jsonArray)))

        assertTrue(Feed(feed.events + (MILWAUKEE to withoutTeams)).read() is EventsRead.Unreadable)
        assertEquals(EventsRead.Unreadable("event: 2 competitions in $MILWAUKEE"), Feed(feed.events + (MILWAUKEE to twoGames)).read())
    }

    /** Checks the games [next] reads after [feed]'s, given the [games] read of [feed], are the changed ones read again; returns them. */
    private fun assertReadAgain(feed: TopicFeed, next: TopicFeed, games: List<FeedEvent>, unchangedSeen: MutableSet<Boolean>): List<FeedEvent> {
        val nextGames = (next.feed.read(before = feed.feed, readBefore = games) as EventsRead.Read).events
        assertEquals(next.feed.read(), EventsRead.Read(nextGames))
        val unchanged = next.feed.events.map { (uid, event) -> feed.feed.events[uid] === event }
        val kept = games.associateBy(FeedEvent::uid)
        assertEquals(unchanged, nextGames.map { game -> kept[game.uid] === game })
        unchangedSeen += unchanged
        return nextGames
    }
}
