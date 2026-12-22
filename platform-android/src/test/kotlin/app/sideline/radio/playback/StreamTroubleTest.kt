package app.sideline.radio.playback

import androidx.media3.common.PlaybackException
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.StreamTrouble
import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.GameScore
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.rules.PlayingScore
import app.sideline.radio.rules.playingScore
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TestTimeSource

/** What turns the reason for connecting or stopping on and off, and what the media card says of a stop. */
class StreamTroubleTest {

    private val time = TestTimeSource()
    private val log = StreamTroubleLog().apply { itemSet("game") }

    @Test
    fun `a first connect says nothing unless the phone is offline, and a stream that played says it dropped`() {
        log.failed(offline = false, now = time.markNow())
        assertNull(log.trouble.value)

        log.failed(offline = true, now = time.markNow())
        assertEquals(StreamTrouble.NoInternet, log.trouble.value)

        log.playing()
        assertNull(log.trouble.value)

        log.failed(offline = false, now = time.markNow())
        assertEquals(StreamTrouble.Dropped, log.trouble.value)
    }

    @Test
    fun `it is over once a part arrives or the listener acts, and another item has not played`() {
        log.playing()
        log.failed(offline = false, now = time.markNow())
        log.clear()
        assertNull(log.trouble.value)

        log.failed(offline = false, now = time.markNow())
        // A radio stream's reconnect sets the same item again.
        log.itemSet("game")
        assertEquals(StreamTrouble.Dropped, log.trouble.value)

        log.itemSet("another")
        assertNull(log.trouble.value)
        log.failed(offline = false, now = time.markNow())
        assertNull(log.trouble.value)
    }

    @Test
    fun `a failure long healed is not why a later rebuffer waits`() {
        log.playing()
        log.failed(offline = false, now = time.markNow())
        time += 5.seconds
        log.waiting(time.markNow())
        assertEquals(StreamTrouble.Dropped, log.trouble.value)

        time += ReconnectTracker.LAPSE
        log.waiting(time.markNow())
        assertNull(log.trouble.value)
    }

    @Test
    fun `a stop blames the connection or the station, and neither for what is not their doing`() {
        val network = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        assertEquals(StreamTrouble.NoInternet, stoppedBy(network, offline = true, isLive = true))
        assertEquals(StreamTrouble.NoInternet, stoppedBy(network, offline = true, isLive = false))
        assertEquals(StreamTrouble.StationUnreachable, stoppedBy(network, offline = false, isLive = true))
        assertEquals(StreamTrouble.StationUnreachable, stoppedBy(PlaybackException.ERROR_CODE_TIMEOUT, offline = false, isLive = true))
        assertNull(stoppedBy(network, offline = false, isLive = false))
        assertNull(stoppedBy(PlaybackException.ERROR_CODE_DECODING_FAILED, offline = false, isLive = true))
        assertNull(stoppedBy(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED, offline = false, isLive = true))
    }

    @Test
    fun `a reason is told while connecting, and after stopping the reason of the give-up`() {
        val givenUp = GivenUp(errorAt = 7.seconds, reason = StreamTrouble.StationUnreachable)
        fun shown(status: NowPlaying.Status) = troubleShown(status, StreamTrouble.Dropped, givenUp)

        assertEquals(StreamTrouble.Dropped, shown(NowPlaying.Status.Loading))
        assertEquals(StreamTrouble.StationUnreachable, shown(NowPlaying.Status.Failed))
        assertNull(shown(NowPlaying.Status.Playing))
        assertNull(shown(NowPlaying.Status.Paused))
    }

    @Test
    fun `the card says playback stopped, or waits for the internet, until the status leaves it`() {
        fun card(status: NowPlaying.Status, trouble: StreamTrouble? = null) = troubleCard(CoreState(now = Instant.parse("2026-12-12T20:30:00Z"), playing = NowPlaying(loaded("ep"), status, trouble = trouble)))?.line

        assertEquals("Stopped: no internet", card(NowPlaying.Status.Failed, StreamTrouble.NoInternet))
        assertEquals("Playback stopped after an error", card(NowPlaying.Status.Failed))
        assertEquals("No internet, still trying", card(NowPlaying.Status.Loading, StreamTrouble.NoInternet))
        assertNull(card(NowPlaying.Status.Loading, StreamTrouble.Dropped))
        assertNull(card(NowPlaying.Status.Loading))
        assertNull(card(NowPlaying.Status.Paused))
        assertNull(troubleCard(CoreState(now = Instant.parse("2026-12-12T20:30:00Z"))))
    }

    @Test
    fun `the stop takes the card's second line, under the score's title when there is a score`() {
        val zone = TimeZone.UTC
        val key = FeedKey(sport = "mbball", start = Instant.parse("2026-12-12T19:30:00Z"), home = "Oklahoma State", away = "Oklahoma")
        val score: PlayingScore = key.playingScore(GameScore(home = "30", away = "28", ScoreState.Current("12:34 - 1st")))

        assertNull(cardText(null, null, zone))
        assertEquals(CardText(title = null, artist = "Stopped: no internet"), cardText(null, "Stopped: no internet", zone))
        assertEquals(CardText(title = score.title, artist = "12:34 - 1st"), cardText(score, null, zone))
        assertEquals(CardText(title = score.title, artist = "Stopped: no internet"), cardText(score, "Stopped: no internet", zone))
    }
}
