package app.sideline.radio

import app.sideline.radio.data.rowsAt
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.HOCKEY_TOPIC
import app.sideline.radio.data.scores.LastSeen
import app.sideline.radio.data.scores.RECORDINGS
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.eventsOf
import app.sideline.radio.data.scores.hockeyEndCheckpoint
import app.sideline.radio.data.scores.hockeyLiveList
import app.sideline.radio.data.scores.topicBroadcasts
import app.sideline.radio.data.scores.topicsOf
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** What the debug receiver logs, per topic on the board (ScoreFixtures' recordings and broadcasts of 2026-12-12). */
class TopicMatchRateTest {

    // Not named in backticks as the tests under src/test are: detekt checks function names here, as it does not there.
    @Test
    fun eachTopicOnTheBoardCountsTheDaysBroadcastsKeyedForItsSportThatItHoldsAndNamesTheRest() {
        val (fbs, fcs) = topicsOf("football")
        val womensHockey = topicsOf("whockey").single()
        val hockeyHeard = Instant.parse("2026-12-13T01:56:32Z")
        val board = Board(
            mapOf(
                HOCKEY_TOPIC to TopicState.Stale(LastSeen(eventsOf(hockeyEndCheckpoint()), at = hockeyHeard)),
                fbs to TopicState.Current(eventsOf(RECORDINGS.single { recording -> recording.topic == fbs }.endCheckpoint())),
                fcs to TopicState.Current(eventsOf(RECORDINGS.single { recording -> recording.topic == fcs }.endCheckpoint())),
                womensHockey to TopicState.Waiting,
            ),
        )
        // Men's hockey's five broadcasts; football's two, Army v Navy on group 80's topic and South Dakota at Tarleton
        // State on 81's; a women's hockey replay; and South Dakota's again, its game put a day later.
        val football = topicBroadcasts().rowsAt(Instant.parse("2026-12-13T01:58:45Z"))
        val southDakota = football.single { row -> row.id == "usd:allaccess-Live-2092" }
        val tomorrow = southDakota.copy(id = "tomorrow", feedKey = southDakota.feedKey?.let { key -> key.copy(start = key.start + 1.days) })
        val rows = hockeyLiveList().rowsAt(hockeyHeard) + football + tomorrow

        val rates = matchRates(rows, board, LocalDate.parse("2026-12-12"), TimeZone.of("America/New_York"))

        assertEquals(
            listOf(
                TopicMatchRate(topic = HOCKEY_TOPIC, state = "stale, last current at $hockeyHeard", matched = 5, keyed = 5, unmatched = emptyList()),
                TopicMatchRate(topic = fbs, state = "current", matched = 1, keyed = 2, unmatched = listOf("South Dakota v Tarleton State (usd:allaccess-Live-2092, 2026-12-13T00:45:00Z), on $fcs")),
                TopicMatchRate(topic = fcs, state = "current", matched = 1, keyed = 2, unmatched = listOf("Army v Navy (goarmy:allaccess-Live-3438, 2026-12-12T20:00:00Z), on $fbs")),
                TopicMatchRate(topic = womensHockey, state = "waiting", matched = 0, keyed = 1, unmatched = listOf("Minnesota v Minnesota State (minnesota:allaccess-Archive-13959, 2026-12-12T21:00:00Z)")),
            ),
            rates,
        )
    }
}
