package app.sideline.radio.playback

import app.sideline.radio.playback.ReconnectTracker.Decision
import app.sideline.radio.playback.ReconnectTracker.Failure
import app.sideline.radio.playback.ReconnectTracker.Listening
import app.sideline.radio.playback.ReconnectTracker.Pick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/** Times in these tests are seconds after [origin]. */
class ReconnectTrackerTest {

    private val tracker = ReconnectTracker()
    private val origin = TestTimeSource().markNow()

    // Not on air yet

    private val usualRules = listOf(Duration.ZERO, 2.seconds, 4.seconds, 8.seconds, 15.seconds).map(Decision::Retry)
    private val game = Pick(mediaId = "game", uri = "https://example.invalid/game.m3u8", live = true)
    private val nextGame = Pick(mediaId = "next-game", uri = "https://example.invalid/next-game.m3u8", live = true)

    @Before
    fun `the listener has pressed play`() = listening(Listening.Waiting, 0)

    // How fast it retries

    @Test
    fun `the first failure is retried at once`() {
        assertEquals(Decision.Retry(Duration.ZERO), drop(0))
    }

    @Test
    fun `with nothing answering it probes at a steady short interval`() {
        drop(0)
        assertEquals(Decision.Retry(2.seconds), drop(5))
        assertEquals(Decision.Retry(2.seconds), drop(50))
    }

    @Test
    fun `a server that answers with errors is retried more and more slowly`() {
        val delays = failEvery(step = 10, from = 0, until = 50, unreachable = false)
        assertEquals(listOf(Duration.ZERO, 2.seconds, 4.seconds, 8.seconds, 15.seconds, 15.seconds).map(Decision::Retry), delays)
    }

    @Test
    fun `failures while the buffer is still playing do not repeat at once`() {
        listening(Listening.Playing, 0)
        assertEquals(Decision.Retry(Duration.ZERO), drop(3600, unreachable = false))
        assertEquals(Decision.Retry(2.seconds), drop(3601, unreachable = false))
        assertEquals(Decision.Retry(2.seconds), drop(3603, unreachable = false))
    }

    // When it gives up

    @Test
    fun `retries stop ten minutes into the silence`() {
        failEvery(step = 30, from = 0, until = 570)
        assertEquals(Decision.Retry(2.seconds), drop(597))
        assertEquals(Decision.GiveUp, drop(598))
    }

    @Test
    fun `a drop at or after the broadcast's scheduled end is still retried`() {
        assertEquals(Decision.Retry(Duration.ZERO), drop(10, endsIn = 0))
        tracker.reset()
        assertEquals(Decision.Retry(Duration.ZERO), drop(20, endsIn = -3600))
    }

    @Test
    fun `a retry that would go out after the scheduled end is still sent`() {
        assertEquals(Decision.Retry(Duration.ZERO), drop(0, endsIn = 20, unreachable = false))
        assertEquals(Decision.Retry(2.seconds), drop(10, endsIn = 10, unreachable = false))
        assertEquals(Decision.Retry(4.seconds), drop(15, endsIn = 5, unreachable = false))
        // The next wait is 8 seconds, with 4 left.
        assertEquals(Decision.Retry(8.seconds), drop(16, endsIn = 4, unreachable = false))
    }

    @Test
    fun `once given up, it stays given up until the listener acts`() {
        failEvery(step = 30, from = 0, until = 570)
        assertEquals(Decision.GiveUp, drop(599))
        assertEquals(Decision.GiveUp, drop(600))
        listening(Listening.Playing, 610)
        listening(Listening.Waiting, 700)
        assertEquals(Decision.GiveUp, drop(701))
        tracker.reset()
        assertEquals(Decision.Retry(Duration.ZERO), drop(710))
    }

    // Past the scheduled end

    @Test
    fun `a drop during steady audio fifteen minutes past the scheduled end is retried`() {
        // Scheduled to end at 100.
        listening(Listening.Playing, 0)
        assertEquals(Decision.Retry(Duration.ZERO), drop(1000, endsIn = -900))
        listening(Listening.Waiting, 1000)
        assertEquals(Decision.Retry(2.seconds), drop(1001, endsIn = -901))
    }

    @Test
    fun `silence past the scheduled end is given up on at two minutes, and not before`() {
        failEvery(step = 10, from = 0, until = 110, endsAt = 0)
        assertEquals(Decision.Retry(2.seconds), drop(117, endsIn = -117))
        assertEquals(Decision.GiveUp, drop(118, endsIn = -118))
    }

    @Test
    fun `an outage running across the scheduled end gets two minutes from where its silence began`() {
        // The audio stops at 250; the broadcast is scheduled to end at 300.
        listening(Listening.Playing, 0)
        assertEquals(Decision.Retry(Duration.ZERO), drop(250, endsIn = 50))
        listening(Listening.Waiting, 250)
        failEvery(step = 10, from = 260, until = 290, endsAt = 300)
        // The first retry that would go out at the end or after it.
        assertEquals(Decision.Retry(2.seconds), drop(298, endsIn = 2))
        failEvery(step = 10, from = 308, until = 358, endsAt = 300)
        assertEquals(Decision.Retry(2.seconds), drop(367, endsIn = -67))
        assertEquals(Decision.GiveUp, drop(368, endsIn = -68))
    }

    @Test
    fun `an outage already longer than two minutes is given up on at its first retry past the scheduled end`() {
        failEvery(step = 30, from = 0, until = 270, endsAt = 300)
        assertEquals(Decision.Retry(2.seconds), drop(297, endsIn = 3))
        assertEquals(Decision.GiveUp, drop(298, endsIn = 2))
    }

    @Test
    fun `a paused player past the scheduled end still gets its three tries`() {
        listening(Listening.Paused, 0)
        assertEquals(Decision.Retry(Duration.ZERO), drop(0, endsIn = -60))
        assertEquals(Decision.Retry(2.seconds), drop(1, endsIn = -61))
        assertEquals(Decision.Retry(2.seconds), drop(4, endsIn = -64))
        assertEquals(Decision.GiveUp, drop(7, endsIn = -67))
    }

    // A wait that starts later than it was granted

    @Test
    fun `a wait that starts late is judged again at the moment its retry now goes out`() {
        failEvery(step = 10, from = 0, until = 110, endsAt = 0)
        // Granted at 110 to go out at 112. Its wait starts at 117 or 118 instead.
        assertEquals(Decision.Retry(2.seconds), waitStarted(117, delay = 2, endsIn = -117))
        assertEquals(Decision.GiveUp, waitStarted(118, delay = 2, endsIn = -118))
        // Given up for good: an open outage would have healed here.
        listening(Listening.Playing, 120)
        listening(Listening.Waiting, 160)
        assertEquals(Decision.GiveUp, drop(161, endsIn = -161))
    }

    @Test
    fun `a wait granted before the scheduled end that now goes out at it is held to two minutes`() {
        failEvery(step = 30, from = 0, until = 270, endsAt = 300)
        assertEquals(Decision.Retry(2.seconds), drop(290, endsIn = 10))
        // Granted at 290 to go out at 292. Its wait starts at 298, so the retry goes out at the end.
        assertEquals(Decision.GiveUp, waitStarted(298, delay = 2, endsIn = 2))
    }

    @Test
    fun `a late wait for an outage the listener has since reset is not limited`() {
        drop(0)
        drop(10)
        tracker.reset()
        assertEquals(Decision.Retry(2.seconds), waitStarted(700, delay = 2))
    }

    @Test
    fun `a late wait for a paused player is not limited by time`() {
        listening(Listening.Paused, 0)
        drop(0)
        drop(10)
        assertEquals(Decision.Retry(2.seconds), waitStarted(700, delay = 2))
    }

    @Test
    fun `with no scheduled end, a wait that starts late is held to the ten minutes`() {
        failEvery(step = 30, from = 0, until = 570)
        assertEquals(Decision.Retry(2.seconds), waitStarted(597, delay = 2))
        assertEquals(Decision.GiveUp, waitStarted(598, delay = 2))
    }

    @Test
    fun `a wait that starts late counts no extra attempt`() {
        drop(0, unreachable = false)
        drop(10, unreachable = false)
        assertEquals(Decision.Retry(2.seconds), waitStarted(13, delay = 2))
        assertEquals(Decision.Retry(4.seconds), drop(20, unreachable = false))
    }

    // What counts as one outage

    @Test
    fun `thirty seconds of audio ends the outage`() {
        drop(0, unreachable = false)
        drop(20, unreachable = false)
        listening(Listening.Playing, 30)
        listening(Listening.Waiting, 60)
        assertEquals(Decision.Retry(Duration.ZERO), drop(65, unreachable = false))
    }

    @Test
    fun `twenty-nine seconds of audio does not`() {
        drop(0, unreachable = false)
        drop(20, unreachable = false)
        listening(Listening.Playing, 30)
        listening(Listening.Waiting, 59)
        assertEquals(Decision.Retry(4.seconds), drop(60, unreachable = false))
    }

    @Test
    fun `a stream that keeps dropping seconds after connecting is given up on after ten minutes`() {
        assertEquals(Decision.Retry(Duration.ZERO), drop(0, unreachable = false))
        val answers = (20L..580L step 20).map { second ->
            listening(Listening.Playing, second - 5)
            listening(Listening.Waiting, second)
            drop(second, unreachable = false)
        }
        assertEquals(Decision.Retry(2.seconds), answers.first())
        assertEquals(Decision.Retry(15.seconds), answers.last())
        listening(Listening.Playing, 595)
        listening(Listening.Waiting, 600)
        assertEquals(Decision.GiveUp, drop(600, unreachable = false))
    }

    @Test
    fun `failures that heal while the audio never stops are never given up on`() {
        listening(Listening.Playing, 0)
        val answers = failEvery(step = 20, from = 100, until = 1300)
        assertEquals(Decision.Retry(Duration.ZERO), answers.first())
        assertTrue(answers.drop(1).all { it == Decision.Retry(2.seconds) })
    }

    @Test
    fun `the ten minutes count from when the audio stopped, not from failures before that`() {
        listening(Listening.Playing, 0)
        failEvery(step = 20, from = 100, until = 1300)
        listening(Listening.Waiting, 1305)
        // The last failure during audio was at 1300: the ten minutes count from there.
        assertEquals(Decision.Retry(2.seconds), drop(1310))
        failEvery(step = 30, from = 1340, until = 1880)
        assertEquals(Decision.Retry(2.seconds), drop(1300 + 597))
        assertEquals(Decision.GiveUp, drop(1300 + 598))
    }

    @Test
    fun `a drop reported before the audio stops is not erased when the audio stops`() {
        // The order the player uses: the error first, then the end of the audio.
        listening(Listening.Playing, 0)
        assertEquals(Decision.Retry(Duration.ZERO), drop(100, unreachable = false))
        listening(Listening.Waiting, 100)
        assertEquals(Decision.Retry(2.seconds), drop(101, unreachable = false))
        assertEquals(Decision.Retry(4.seconds), drop(104, unreachable = false))
    }

    @Test
    fun `a failure long after the last one starts a new outage, even with no audio in between`() {
        // A hiccup at the start of a twelve-minute phone call, then the stale connection fails after it.
        assertEquals(Decision.Retry(Duration.ZERO), drop(0))
        assertEquals(Decision.Retry(Duration.ZERO), drop(720))
        assertEquals(Decision.Retry(2.seconds), drop(725))
    }

    @Test
    fun `a failure fifty-nine seconds after the last one is still the same outage`() {
        drop(0)
        assertEquals(Decision.Retry(2.seconds), drop(59))
    }

    // Paused

    @Test
    fun `a paused player gets three tries and then leaves the network alone`() {
        listening(Listening.Paused, 0)
        assertEquals(Decision.Retry(Duration.ZERO), drop(0))
        assertEquals(Decision.Retry(2.seconds), drop(1))
        assertEquals(Decision.Retry(2.seconds), drop(4))
        assertEquals(Decision.GiveUp, drop(7))
    }

    @Test
    fun `a pause or a new item forgets the outage`() {
        drop(0, unreachable = false)
        drop(30, unreachable = false)
        tracker.reset()
        assertEquals(Decision.Retry(Duration.ZERO), drop(50, unreachable = false))
    }

    @Test
    fun `repeated reports of playing do not restart the stretch of audio`() {
        drop(0)
        listening(Listening.Playing, 10)
        listening(Listening.Playing, 35)
        listening(Listening.Waiting, 41)
        assertEquals(Decision.Retry(Duration.ZERO), drop(42))
    }

    @Test
    fun `a live broadcast answering 404 before any audio is not on air, said within ten seconds`() {
        tracker.onItemSet(game)
        val answers = listOf(0L, 0L, 2L, 6L).map { answered(it, 404) }
        assertEquals(listOf(Decision.Retry(Duration.ZERO), Decision.Retry(2.seconds), Decision.Retry(4.seconds), Decision.NotOnAir), answers)
        // It stays so until the listener acts.
        assertEquals(Decision.NotOnAir, answered(7, 404))
        assertEquals(Decision.NotOnAir, drop(8))
        assertEquals(Decision.NotOnAir, waitStarted(9, delay = 2))
    }

    @Test
    fun `a live broadcast answering 502 before any audio is not on air either`() {
        tracker.onItemSet(game)
        assertEquals(Decision.NotOnAir, listOf(0L, 0L, 2L, 6L).map { answered(it, 502) }.last())
    }

    @Test
    fun `a 404 after the broadcast played is a drop and gets the usual ten minutes`() {
        tracker.onItemSet(game)
        listening(Listening.Playing, 0)
        listening(Listening.Waiting, 40)
        val answers = (40L..610L step 30).map { answered(it, 404) }
        assertEquals(usualRules.take(4), answers.take(4))
        assertTrue(answers.drop(4).all { it == Decision.Retry(15.seconds) })
        assertEquals(Decision.GiveUp, answered(640, 404))
    }

    @Test
    fun `audio that comes during the short try makes the next 404s drops`() {
        tracker.onItemSet(game)
        answered(0, 404)
        answered(0, 404)
        // On air at 3, gone again at 20: too short to end the outage.
        listening(Listening.Playing, 3)
        listening(Listening.Waiting, 20)
        assertEquals(usualRules.drop(2), listOf(20L, 24L, 32L).map { answered(it, 404) })
    }

    @Test
    fun `with no network before any audio it keeps probing for the ten minutes`() {
        tracker.onItemSet(game)
        val answers = failEvery(step = 5, from = 0, until = 595)
        assertEquals(Decision.Retry(Duration.ZERO), answers.first())
        assertTrue(answers.drop(1).all { it == Decision.Retry(2.seconds) })
        assertEquals(Decision.GiveUp, drop(598))
    }

    @Test
    fun `after a stretch with no network, the first answers that nothing is there still get a few tries`() {
        tracker.onItemSet(game)
        failEvery(step = 5, from = 0, until = 30)
        val answers = listOf(32L, 32L, 34L, 38L).map { answered(it, 404) }
        assertEquals(listOf(Decision.Retry(Duration.ZERO), Decision.Retry(2.seconds), Decision.Retry(4.seconds), Decision.NotOnAir), answers)
    }

    @Test
    fun `the verdict on one broadcast does not carry over to the next`() {
        tracker.onItemSet(game)
        listOf(0L, 0L, 2L).forEach { answered(it, 404) }
        assertEquals(Decision.NotOnAir, answered(6, 404))
        // The next one plays, then drops with a 404.
        tracker.onItemSet(nextGame)
        listening(Listening.Playing, 10)
        listening(Listening.Waiting, 60)
        assertEquals(usualRules.take(4), listOf(60L, 61L, 63L, 67L).map { answered(it, 404) })
    }

    @Test
    fun `audio from one broadcast does not count for the next`() {
        tracker.onItemSet(game)
        listening(Listening.Playing, 0)
        listening(Listening.Waiting, 100)
        tracker.onItemSet(nextGame)
        assertEquals(Decision.NotOnAir, listOf(100L, 100L, 102L, 106L).map { answered(it, 404) }.last())
    }

    @Test
    fun `the same id on another stream is another broadcast`() {
        tracker.onItemSet(game)
        listening(Listening.Playing, 0)
        listening(Listening.Waiting, 100)
        tracker.onItemSet(game.copy(uri = "https://example.invalid/other.mp3"))
        assertEquals(Decision.NotOnAir, listOf(100L, 100L, 102L, 106L).map { answered(it, 404) }.last())
    }

    @Test
    fun `trying again after the verdict gets a fresh short try`() {
        tracker.onItemSet(game)
        listOf(0L, 0L, 2L, 6L).forEach { answered(it, 404) }
        tracker.reset()
        val answers = listOf(300L, 300L, 302L, 306L).map { answered(it, 404) }
        assertEquals(listOf(Decision.Retry(Duration.ZERO), Decision.Retry(2.seconds), Decision.Retry(4.seconds), Decision.NotOnAir), answers)
    }

    @Test
    fun `a pause and a resume on a fresh connection do not make a broadcast that played count as not started`() {
        tracker.onItemSet(game)
        listening(Listening.Playing, 0)
        listening(Listening.Paused, 600)
        tracker.reset()
        // A radio stream resumes on a fresh connection, which sets the same item again.
        tracker.onItemSet(game)
        listening(Listening.Waiting, 900)
        tracker.reset()
        assertEquals(usualRules, listOf(900L, 900L, 902L, 906L, 914L).map { answered(it, 404) })
    }

    @Test
    fun `a replay or an episode answering 404 gets the usual rules`() {
        tracker.onItemSet(Pick(mediaId = "replay", uri = "https://example.invalid/replay.m3u8", live = false))
        assertEquals(usualRules, listOf(0L, 0L, 2L, 6L, 14L).map { answered(it, 404) })
    }

    @Test
    fun `other statuses before any audio get the usual rules`() {
        // A hundred seconds apart, so each is an outage of its own.
        for ((start, status) in listOf(0L to 403, 100L to 500, 200L to 503)) {
            tracker.onItemSet(game.copy(mediaId = "game-$status"))
            assertEquals("status $status", usualRules, listOf(0L, 0L, 2L, 6L, 14L).map { answered(start + it, status) })
        }
    }

    @Test
    fun `a paused player that never got audio gets its three tries, not the verdict`() {
        tracker.onItemSet(game)
        listening(Listening.Paused, 0)
        val answers = listOf(0L, 0L, 2L, 6L).map { answered(it, 404) }
        assertEquals(listOf(Decision.Retry(Duration.ZERO), Decision.Retry(2.seconds), Decision.Retry(4.seconds), Decision.GiveUp), answers)
    }

    @Test
    fun `a paused player gets three tries whatever failed first`() {
        tracker.onItemSet(game)
        listening(Listening.Paused, 0)
        val answers = listOf(drop(0), drop(1), answered(3, 404), answered(7, 404))
        assertEquals(listOf(Decision.Retry(Duration.ZERO), Decision.Retry(2.seconds), Decision.Retry(4.seconds), Decision.GiveUp), answers)
    }

    private fun drop(second: Long, endsIn: Long? = null, unreachable: Boolean = true) = tracker.onDropped(now = at(second), endsIn = endsIn?.seconds, failure = if (unreachable) Failure.Unreachable else Failure.Other)

    /** A server answered [status]. */
    private fun answered(second: Long, status: Int) = tracker.onDropped(at(second), null, Failure.HttpStatus(status))

    private fun listening(to: Listening, second: Long) = tracker.onListeningChanged(to, at(second))

    private fun waitStarted(second: Long, delay: Long, endsIn: Long? = null) = tracker.onWaitStarted(now = at(second), endsIn = endsIn?.seconds, delay = delay.seconds)

    private fun at(second: Long) = origin + second.seconds

    /**
     * Fails at every [step] seconds from [from] up to and including [until]; returns each answer.
     * [endsAt] is the broadcast's scheduled end, in the same seconds.
     */
    private fun failEvery(step: Long, from: Long, until: Long, unreachable: Boolean = true, endsAt: Long? = null) = (from..until step step).map { drop(it, endsIn = endsAt?.minus(it), unreachable = unreachable) }
}
