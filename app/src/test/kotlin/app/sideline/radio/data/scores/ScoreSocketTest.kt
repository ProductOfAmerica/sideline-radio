package app.sideline.radio.data.scores

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private const val TOPIC = SCOREBOARD_TOPIC
private const val WOMEN = "scoreboard-basketball-womens-college-basketball-50"

// Milwaukee v UIC, which scored during the recording.
private const val MILWAUKEE = "s:40~l:41~e:401926871"

// Just before the C reply came, and the checkpoint read as the replay ended and the first P came, in the same millisecond.
private val OPENED: Instant = Instant.parse("2026-12-12T20:23:47.000Z")
private val READ: Instant = Instant.parse("2026-12-12T20:23:47.277Z")

/** The connection and its topics as [after] steers them, over the recorded frames at the times they came (ScoreFixtures). */
class ScoreSocketTest {

    private val arrivals = scoreboardArrivals()
    private val frames = arrivals.map { arrival -> SocketEvent.Arrived(parseFrame(arrival.text, JavaZlibInflater), arrival.at) }
    private val sid = (frames.first().frame as Frame.Connected).sid
    private val checkpoint = frames.map(SocketEvent.Arrived::frame).filterIsInstance<Frame.Checkpoint>().single()
    private val hFrame = frames.single { it.frame == checkpoint }

    // The C and S replies and the H, as they came.
    private val untilH = frames.take(3)
    private val afterCheckpoint = frames.drop(untilH.size)

    // The R frames the server sent right after the H, replaying from the checkpoint to then. They came 0.2 s
    // after it, while the checkpoint was being fetched.
    private val replay = afterCheckpoint.takeWhile { arrived -> opOf(arrived) == "R" }
    private val live = afterCheckpoint.drop(replay.size)
    private val start = listOf(SocketEvent.Wanted(setOf(TOPIC)), SocketEvent.Opened(OPENED))

    // The hockey recording, for its B frames: its C, S and H, then what came after.
    private val hockey = hockeyArrivals().map { arrival -> SocketEvent.Arrived(parseFrame(arrival.text, JavaZlibInflater), arrival.at) }
    private val hockeyLive = hockey.drop(3)

    // The first B after a change: the hockey recording's first came before any.
    private val heartbeat = hockeyLive.dropWhile { it.frame !is Frame.Numbered }.first { it.frame == Frame.Heartbeat }

    @Test
    fun `the recorded frames on the checkpoint, fetched while the replay came, end at the checkpoint the server kept at the marker`() {
        val wanted = ScoreSocket().after(SocketEvent.Wanted(setOf(TOPIC)))
        assertEquals(listOf(SocketStep.Connect), wanted.steps)
        val opened = wanted.socket.after(SocketEvent.Opened(OPENED))
        assertEquals(listOf(SocketStep.Send("""{"op":"C"}""")), opened.steps)
        val subscribed = opened.socket.after(frames[0])
        assertEquals(listOf(SocketStep.Send("""{"op":"S","sid":"$sid","tc":"$TOPIC"}""")), subscribed.steps)
        val atCheckpoint = subscribed.socket.through(untilH.drop(1))
        assertEquals(listOf(SocketStep.Fetch(checkpoint)), atCheckpoint.steps)

        // Kept for after the checkpoint, and nothing shown yet.
        val fetching = atCheckpoint.socket.through(replay)
        assertEquals(replay.size, (fetching.socket.topics.getValue(TOPIC) as TopicPhase.Fetching).buffered.size)
        assertEquals(TopicState.Waiting, fetching.socket.board().topics[TOPIC])

        val read = fetching.socket.after(SocketEvent.CheckpointRead(checkpoint, scoreboardCheckpoint(), READ))
        val ended = read.socket.through(live)

        // No resync and no drop on the way.
        assertEquals(emptyList<SocketStep>(), read.steps + ended.steps)
        val following = ended.socket.topics.getValue(TOPIC) as TopicPhase.Following
        assertEquals(41779268, following.feed.last)
        assertEquals((feedOf(scoreboardEndCheckpoint()) as FeedRead.Read).feed.byValue(), following.feed.feed.byValue())
        assertEquals(Board(mapOf(TOPIC to TopicState.Current(following.events))), ended.socket.board())
        // Milwaukee scored on the way, from 20 to 25.
        assertEquals(listOf("25", "17"), following.events.single { it.uid == MILWAUKEE }.teams.map(FeedTeam::score))
    }

    @Test
    fun `a missed message turns the topic stale as of its last message, and its own H and replay bring it back`() {
        val following = currentAt(read = READ)
        // The second change after the replay; the first is applied.
        val missing = live.filter { it.frame is Frame.Patch }[1]
        val before = live.takeWhile { it != missing }

        val lost = following.through(before).socket.after(live[before.size + 1])

        val heard = before.last().at
        val shown = following.through(before).socket.board().topics.getValue(TOPIC) as TopicState.Current
        assertEquals(TopicState.Stale(LastSeen(shown.events, at = heard)), lost.socket.board().topics[TOPIC])
        // Current for under STEADY: the second try in a row waits.
        val missed = (missing.frame as Frame.Patch).mid
        assertEquals(listOf(SocketStep.Resync(TOPIC, reason = "message ${missed + 1} after ${missed - 1}", delay = 2.seconds)), lost.steps)

        // Its changes until the new H are dropped: the replay after the H carries them.
        val waiting = lost.socket.through(live.drop(before.size + 2).take(2))
        val again = waiting.socket.after(SocketEvent.ResyncDue(TOPIC))
        assertEquals(listOf(SocketStep.Send("""{"op":"S","sid":"$sid","tc":"$TOPIC"}""")), again.steps)
        // The server answers with an H and its replay; the recorded ones stand in for them.
        val back = again.socket.through(listOf(hFrame) + replay)
            .socket.after(SocketEvent.CheckpointRead(checkpoint, scoreboardCheckpoint(), READ))
            .socket.through(live)

        val ended = back.socket.topics.getValue(TOPIC) as TopicPhase.Following
        assertEquals((feedOf(scoreboardEndCheckpoint()) as FeedRead.Read).feed.byValue(), ended.feed.feed.byValue())
        assertTrue(back.socket.board().topics[TOPIC] is TopicState.Current)
    }

    @Test
    fun `a missed message shows the topic as of the last message it applied, not a B after it`() {
        val upToHeartbeat = hockeyLive.takeWhile { it != heartbeat } + heartbeat
        val applied = upToHeartbeat.last { it.frame is Frame.Numbered }
        val following = hockeyCurrent().through(upToHeartbeat).socket
        val afterGap = SocketEvent.Arrived(Frame.Marker(HOCKEY_TOPIC, (applied.frame as Frame.Numbered).mid + 2), heartbeat.at + 1.seconds)

        val shown = following.board().topics.getValue(HOCKEY_TOPIC) as TopicState.Current
        assertEquals(TopicState.Stale(LastSeen(shown.events, at = applied.at)), following.after(afterGap).socket.board().topics[HOCKEY_TOPIC])
    }

    @Test
    fun `a topic that loses its place after following for STEADY asks for its H again at once`() {
        val following = currentAt(read = READ)
        val missing = live.indices.first { index -> live[index].frame is Frame.Patch && (live[index].at - READ) >= STEADY && live[index + 1].frame is Frame.Numbered }

        val lost = following.through(live.take(missing)).socket.after(live[missing + 1])

        assertEquals(Duration.ZERO, (lost.steps.single() as SocketStep.Resync).delay)
    }

    @Test
    fun `a change that cannot be applied, or a payload that cannot be read, loses the place as a missed message does`() {
        val following = currentAt(read = READ)
        val next = (live.first().frame as Frame.Patch).mid
        val at = live.first().at
        val unappliable = SocketEvent.Arrived(Frame.Patch(TOPIC, next, decodePatches("""{"ts":1,"~c":0,"pl":[{"op":"replace","path":"s:40~l:41~e:1~c:1/fullStatus/clock","value":1}]}""", JavaZlibInflater)), at)
        val unreadable = SocketEvent.Arrived(Frame.Patch(TOPIC, next, decodePatches("""{"ts":1,"~c":2,"pl":"x"}""", JavaZlibInflater)), at)

        assertEquals(listOf(SocketStep.Resync(TOPIC, reason = "replace s:40~l:41~e:1~c:1/fullStatus/clock", delay = 2.seconds)), following.after(unappliable).steps)
        assertEquals(TopicPhase.Resyncing::class, following.after(unreadable).socket.topics.getValue(TOPIC)::class)
    }

    @Test
    fun `a checkpoint that cannot be fetched or read is tried again, each time after a longer wait`() {
        val fetching = ScoreSocket().through(start + untilH).socket

        val failed = fetching.after(SocketEvent.CheckpointFailed(checkpoint, "SocketTimeoutException: timeout", READ))
        assertEquals(listOf(SocketStep.Resync(TOPIC, reason = "SocketTimeoutException: timeout", delay = 2.seconds)), failed.steps)
        val unreadable = failed.socket.after(SocketEvent.ResyncDue(TOPIC)).socket.after(hFrame).socket.after(SocketEvent.CheckpointRead(checkpoint, "<html>", READ))
        assertEquals(4.seconds, (unreadable.steps.single() as SocketStep.Resync).delay)
        // Only for the H it was asked for: one replaced by a newer H is let go.
        assertEquals(SocketTurn(fetching), fetching.after(SocketEvent.CheckpointRead(checkpoint.copy(mid = 1), scoreboardCheckpoint(), READ)))
    }

    @Test
    fun `a checkpoint that never reads is fetched after ever longer waits, which a new connection does not start over`() {
        val waits = unreadable(ScoreSocket().through(start + untilH).socket, times = 10).map(::resyncWait)

        assertEquals(listOf(2L, 4L, 8L, 15L, 30L, 60L, 120L, 240L, 240L, 240L).map { it.seconds }, waits)

        // A new connection asks for its H at once, as for every topic, and a checkpoint that still does not read waits on.
        val ended = unreadable(ScoreSocket().through(start + untilH).socket, times = 5).last().socket
            .after(SocketEvent.Ended("SocketException: Software caused connection abort", OPENED + STEADY)).socket
        val again = ended.through(listOf(SocketEvent.RetryDue, SocketEvent.Opened(OPENED + STEADY)) + untilH).socket
        assertEquals(60.seconds, resyncWait(again.after(SocketEvent.CheckpointRead(checkpoint, "<html>", READ + STEADY))))
    }

    @Test
    fun `checkpoints that do not read wait ever longer for any topic, across connections, until one reads, and losing its place while they read keeps the short waits`() {
        val gap = SocketEvent.Arrived(Frame.Marker(TOPIC, (live.first().frame as Frame.Patch).mid + 1), live.first().at)

        fun readAgain(socket: ScoreSocket) = socket.after(SocketEvent.ResyncDue(TOPIC)).socket.through(listOf(hFrame) + replay)
            .socket.after(SocketEvent.CheckpointRead(checkpoint, scoreboardCheckpoint(), READ)).socket

        // Current from its first checkpoint, it loses its place each time under STEADY while its checkpoints read: 2 s,
        // then 4, 8 and 15 s.
        val losses = generateSequence(currentAt(read = READ).after(gap)) { lost -> readAgain(lost.socket).after(gap) }.take(5).toList()
        assertEquals(listOf(2L, 4L, 8L, 15L, 15L).map { it.seconds }, losses.map(::resyncWait))

        // Its checkpoints then not reading wait ever longer, as a topic's that was never current.
        val failing = unreadable(losses.first().socket, times = 9, resyncFirst = true)
        assertEquals(listOf(2L, 4L, 8L, 15L, 30L, 60L, 120L, 240L, 240L).map { it.seconds }, failing.map(::resyncWait))

        // A new connection does not start the run over.
        val ended = failing[4].socket.after(SocketEvent.Ended("SocketException: Software caused connection abort", OPENED + STEADY)).socket
        val again = ended.through(listOf(SocketEvent.RetryDue, SocketEvent.Opened(OPENED + STEADY)) + untilH).socket
        assertEquals(60.seconds, resyncWait(again.after(SocketEvent.CheckpointRead(checkpoint, "<html>", READ + STEADY))))

        // One that reads does: its place lost under STEADY waits by the tries in a row before it, and checkpoints that
        // do not read after that wait from the shortest again.
        val current = readAgain(failing.last().socket)
        assertTrue(current.board().topics[TOPIC] is TopicState.Current)
        val lostAgain = current.after(gap)
        assertEquals(15.seconds, resyncWait(lostAgain))
        assertEquals(listOf(2L, 4L, 8L).map { it.seconds }, unreadable(lostAgain.socket, times = 3, resyncFirst = true).map(::resyncWait))
    }

    @Test
    fun `the watchdog ends a connection that has sent nothing, B and H frames included, for SILENCE`() {
        val following = hockeyCurrent()
        val upToHeartbeat = following.through(hockeyLive.takeWhile { it != heartbeat } + heartbeat).socket

        // A B frame moves it.
        assertEquals(heartbeat.at + SILENCE, upToHeartbeat.silentAt())
        // A watchdog set before the last message came is let go.
        assertEquals(SocketTurn(upToHeartbeat), upToHeartbeat.after(SocketEvent.Silent(heartbeat.at + SILENCE - 1.milliseconds)))

        val silent = upToHeartbeat.after(SocketEvent.Silent(heartbeat.at + SILENCE))

        // Open far longer than STEADY: the next try goes at once.
        assertEquals(listOf(SocketStep.Drop("no message for 30 s", retryAfter = Duration.ZERO)), silent.steps)
        assertEquals(Link.Waiting, silent.socket.link)
        assertNull(silent.socket.silentAt())
        val held = (upToHeartbeat.topics.getValue(HOCKEY_TOPIC) as TopicPhase.Following).events
        assertEquals(Board(mapOf(HOCKEY_TOPIC to TopicState.Stale(LastSeen(held, at = heartbeat.at)))), silent.socket.board())
        // An H moves it too, as the first one did.
        assertEquals(hFrame.at + SILENCE, ScoreSocket().through(start + untilH).socket.silentAt())
    }

    @Test
    fun `a connection that ends is tried again, at once after a steady one, then after 2, 4, 8 and 15 s`() {
        val steadyEnd = currentAt(read = READ).after(SocketEvent.Ended("closed by the server: 1001", OPENED + STEADY))
        assertEquals(Duration.ZERO, (steadyEnd.steps.single() as SocketStep.Drop).retryAfter)

        val waits = failingConnects(6).map { turn -> (turn.steps.single() as SocketStep.Drop).retryAfter }

        assertEquals(listOf(2L, 4L, 8L, 15L, 15L, 15L).map { it.seconds }, waits)
    }

    @Test
    fun `Live is told after three failed connects in a row, not after one or two, and no longer once one connects`() {
        val failing = failingConnects(3)

        assertEquals(listOf(false, false, true), failing.map { turn -> turn.socket.board().cannotConnect })
        val connected = failing.last().socket.through(listOf(SocketEvent.RetryDue, SocketEvent.Opened(OPENED), frames[0])).socket
        assertFalse(connected.board().cannotConnect)
        // A socket that opens and fails before the server answers C has not connected.
        val notAnswered = failing.last().socket.through(listOf(SocketEvent.RetryDue, SocketEvent.Opened(OPENED), SocketEvent.Ended("EOFException: null", OPENED))).socket
        assertEquals(4, notAnswered.failedConnects)
    }

    @Test
    fun `a topic stale since the connection ended is current again once the next connection reads its checkpoint`() {
        val ended = currentAt(read = READ).after(SocketEvent.Ended("SocketException: Software caused connection abort", OPENED + STEADY)).socket
        assertTrue(ended.board().topics[TOPIC] is TopicState.Stale)

        val back = ended.through(listOf(SocketEvent.RetryDue, SocketEvent.Opened(OPENED + STEADY)) + untilH + replay)
        assertTrue(back.socket.board().topics[TOPIC] is TopicState.Stale)
        val current = back.socket.after(SocketEvent.CheckpointRead(checkpoint, scoreboardCheckpoint(), READ + STEADY))

        assertTrue(current.socket.board().topics[TOPIC] is TopicState.Current)
    }

    @Test
    fun `topics share the connection, each subscribed and let go on it, and one losing its place leaves the other current`() {
        val following = currentAt(read = READ)

        val both = following.after(SocketEvent.Wanted(setOf(TOPIC, WOMEN)))
        assertEquals(listOf(SocketStep.Send("""{"op":"S","sid":"$sid","tc":"$WOMEN"}""")), both.steps)
        val womensCheckpoint = Frame.Checkpoint(WOMEN, mid = 1819158, url = "https://fcast.espncdn.com/FastcastService/pubsub/profiles/12000/topic/$WOMEN/message/1819158/checkpoint")
        val at = live.first().at
        val womenFollowing = both.socket.through(
            listOf(SocketEvent.Arrived(womensCheckpoint, at), SocketEvent.CheckpointRead(womensCheckpoint, """{"events":[]}""", at)),
        ).socket
        assertEquals(TopicState.Current(emptyList()), womenFollowing.board().topics[WOMEN])

        // Their ids run apart, as measured: the men's next one says nothing about the women's.
        val lost = womenFollowing.through(listOf(live.first(), SocketEvent.Arrived(Frame.Marker(WOMEN, mid = 1819160), at)))
        assertEquals(listOf(SocketStep.Resync(WOMEN, reason = "message 1819160 after 1819158", delay = 2.seconds)), lost.steps)
        assertTrue(lost.socket.board().topics[TOPIC] is TopicState.Current)

        val menOnly = lost.socket.after(SocketEvent.Wanted(setOf(TOPIC)))
        assertEquals(listOf(SocketStep.Send("""{"op":"U","sid":"$sid","tc":"$WOMEN"}""")), menOnly.steps)
        assertEquals(setOf(TOPIC), menOnly.socket.topics.keys)
        // What it held while current, kept.
        assertEquals(TopicState.Stale(LastSeen(emptyList(), at)), menOnly.socket.board().topics[WOMEN])
        // The resync set before it was let go comes to nothing.
        assertEquals(SocketTurn(menOnly.socket), menOnly.socket.after(SocketEvent.ResyncDue(WOMEN)))
    }

    @Test
    fun `a topic the server has not is missing`() {
        val refused = Frame.Refused(WOMEN, reason = """rc 404: {"error": "No such Topic."}""")

        val socket = ScoreSocket().through(listOf(SocketEvent.Wanted(setOf(WOMEN)), SocketEvent.Opened(OPENED), frames[0], SocketEvent.Arrived(refused, OPENED))).socket

        assertEquals(TopicState.Missing(refused.reason), socket.board().topics[WOMEN])
    }

    @Test
    fun `with nothing wanted the connection is closed and nothing retried, and wanting a topic again starts afresh`() {
        val failing = failingConnects(3).last().socket

        val closed = currentAt(read = READ).after(SocketEvent.Wanted(emptySet()))
        assertEquals(listOf(SocketStep.Drop("no topic wanted", retryAfter = null)), closed.steps)
        // Never current, so nothing kept.
        assertEquals(SocketTurn(ScoreSocket()), failing.after(SocketEvent.Wanted(emptySet())).copy(steps = emptyList()))
        assertEquals(setOf(TOPIC), closed.socket.kept.keys)
        // A retry set before is let go.
        assertEquals(SocketTurn(closed.socket), closed.socket.after(SocketEvent.RetryDue))

        val again = closed.socket.after(SocketEvent.Wanted(setOf(TOPIC)))
        assertEquals(listOf(SocketStep.Connect), again.steps)
        assertEquals(Link.Connecting, again.socket.link)
        assertEquals(0, again.socket.failedConnects)
    }

    @Test
    fun `a topic let go shows what it held as of the connection's last message, stale, until it is wanted again and current`() {
        val following = currentAt(read = READ).through(live).socket
        val events = (following.topics.getValue(TOPIC) as TopicPhase.Following).events
        val lastHeard = live.last().at

        val closed = following.after(SocketEvent.Wanted(emptySet())).socket
        val held = TopicState.Stale(LastSeen(events, lastHeard))
        assertEquals(Board(mapOf(TOPIC to held)), closed.board())

        // Wanted again, it shows the same until its checkpoint comes, then the feed as it is now.
        val again = closed.through(start + untilH)
        assertEquals(Board(mapOf(TOPIC to held)), again.socket.board())
        val current = again.socket.after(SocketEvent.CheckpointRead(checkpoint, scoreboardCheckpoint(), READ)).socket.board()
        assertTrue(current.topics.getValue(TOPIC) is TopicState.Current)
        assertEquals(emptyMap<String, LastSeen>(), again.socket.kept)

        // Kept when the connection ends meanwhile, and when another topic is let go.
        val ended = closed.after(SocketEvent.Wanted(setOf(WOMEN))).socket.after(SocketEvent.Ended("connect: SocketTimeoutException: timeout", OPENED)).socket
        assertEquals(held, ended.board().topics[TOPIC])
    }

    @Test
    fun `the network coming back connects at once, not after the wait counted while it was gone`() {
        val waiting = failingConnects(5).last()
        assertEquals(15.seconds, (waiting.steps.single() as SocketStep.Drop).retryAfter)

        val back = waiting.socket.after(SocketEvent.NetworkReturned)

        assertEquals(listOf(SocketStep.Connect), back.steps)
        assertEquals(Link.Connecting, back.socket.link)
        // The retry set before comes to nothing.
        assertEquals(SocketTurn(back.socket), back.socket.after(SocketEvent.RetryDue))
        // A try that fails right after waits as a first failure does, not 15 s.
        val failedAgain = back.socket.after(SocketEvent.Ended("host: UnknownHostException: Unable to resolve host", OPENED))
        assertEquals(2.seconds, (failedAgain.steps.single() as SocketStep.Drop).retryAfter)
        // Still not connected: Live keeps saying so until one connects.
        assertTrue(failedAgain.socket.board().cannotConnect)
    }

    @Test
    fun `a try under way when the network comes back is left to end, and if it fails the next waits as after a first failure`() {
        val trying = failingConnects(5).last().socket.after(SocketEvent.RetryDue).socket
        assertEquals(Link.Connecting, trying.link)

        val back = trying.after(SocketEvent.NetworkReturned)

        assertEquals(SocketTurn(trying.copy(unsteady = 0)), back)
        val failed = back.socket.after(SocketEvent.Ended("connect: SocketTimeoutException: timeout", OPENED))
        assertEquals(2.seconds, (failed.steps.single() as SocketStep.Drop).retryAfter)
    }

    @Test
    fun `the network coming back changes nothing with no connection wanted or one open`() {
        val open = currentAt(read = READ)

        for (socket in listOf(ScoreSocket(), open)) {
            assertEquals(SocketTurn(socket), socket.after(SocketEvent.NetworkReturned))
        }
    }

    /** The topic followed from the recorded checkpoint, read at [read], its replay applied. */
    private fun currentAt(read: Instant): ScoreSocket = ScoreSocket().through(start + untilH + replay).socket.after(SocketEvent.CheckpointRead(checkpoint, scoreboardCheckpoint(), read)).socket

    /** The hockey topic followed from its recorded checkpoint, read the moment its H came. */
    private fun hockeyCurrent(): ScoreSocket {
        val hockeyH = hockey[2]
        val read = SocketEvent.CheckpointRead(hockeyH.frame as Frame.Checkpoint, hockeyCheckpoint(), hockeyH.at)
        return ScoreSocket().through(listOf(SocketEvent.Wanted(setOf(HOCKEY_TOPIC)), SocketEvent.Opened(hockey.first().at)) + hockey.take(3) + read).socket
    }

    /**
     * [times] checkpoints in a row of the topic that do not read, each turn as it ended. [socket] is fetching the first,
     * or with [resyncFirst] waiting to subscribe again.
     */
    private fun unreadable(socket: ScoreSocket, times: Int, resyncFirst: Boolean = false): List<SocketTurn> {
        fun next(from: ScoreSocket, resync: Boolean): SocketTurn {
            val fetching = if (resync) from.after(SocketEvent.ResyncDue(TOPIC)).socket.after(hFrame).socket else from
            return fetching.after(SocketEvent.CheckpointRead(checkpoint, "<html>", READ))
        }
        return generateSequence(next(socket, resyncFirst)) { turn -> next(turn.socket, resync = true) }.take(times).toList()
    }

    private fun resyncWait(turn: SocketTurn): Duration = (turn.steps.single() as SocketStep.Resync).delay

    /** [count] tries in a row that fail before the socket opens, each turn as it ended. */
    private fun failingConnects(count: Int): List<SocketTurn> {
        val first = ScoreSocket().after(SocketEvent.Wanted(setOf(TOPIC))).socket.after(SocketEvent.Ended("host: UnknownHostException: Unable to resolve host", OPENED))
        return generateSequence(first) { turn -> turn.socket.after(SocketEvent.RetryDue).socket.after(SocketEvent.Ended("host: UnknownHostException: Unable to resolve host", OPENED)) }.take(count).toList()
    }

    private fun ScoreSocket.through(events: List<SocketEvent>): SocketTurn = events.fold(SocketTurn(this)) { turn, event -> turn.socket.after(event).let { next -> SocketTurn(next.socket, turn.steps + next.steps) } }

    private fun opOf(arrived: SocketEvent.Arrived): String = FASTCAST_JSON.parseToJsonElement(arrivals[frames.indexOf(arrived)].text).jsonObject.getValue("op").jsonPrimitive.content
}
