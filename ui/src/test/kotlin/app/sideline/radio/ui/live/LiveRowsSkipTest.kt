package app.sideline.radio.ui.live

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.snapshots.Snapshot
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.eventsOf
import app.sideline.radio.data.scores.scoreboardCheckpoint
import app.sideline.radio.data.scores.scoreboardLiveList
import app.sideline.radio.data.scores.topicsOf
import app.sideline.radio.ui.AtOnce
import app.sideline.radio.ui.NoNodes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Instant

/** Live's rows as Compose compares them. Its selector makes every row again at each change of the board. */
class LiveRowsSkipTest {

    // The Live list and the men's scoreboard as recorded: games in play, with their scores.
    private val at = Instant.parse("2026-12-12T20:25:48Z")
    private val board = Board(mapOf(topicsOf("mbball").single() to TopicState.Current(eventsOf(scoreboardCheckpoint()))))

    @Test
    fun `a row made again equal to the one shown is not composed again, nor for the day compactRows reads again`() {
        val shown = rows()
        val again = rows()
        assertTrue(shown.any { row -> row.gameScore != null })
        assertEquals(shown, again)
        assertTrue(shown.zip(again).none { (row, made) -> row === made })

        assertEquals(emptyList<String>(), composedAgain(shown, again))
    }

    private fun rows(): List<Matchup> = todayAt(at, scoreboardLiveList(), TimeZone.currentSystemDefault(), board = board).let { it.mine + it.onAir + it.later + it.finished }

    /** The ids of the rows composed again when the list shown goes from [shown] to [again], each given the day as compactRows gives it. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun composedAgain(shown: List<Matchup>, again: List<Matchup>): List<String> {
        val composed = Composed()
        runTest {
            // Every write lands, as the list Live gets after a change of the board differs in the row it changed. Under
            // the default policy an equal list is dropped, and nothing is composed again whatever Compose compares.
            val list = mutableStateOf(shown, neverEqualPolicy())
            val recomposer = Recomposer(coroutineContext)
            launch(AtOnce) { recomposer.runRecomposeAndApplyChanges() }
            val composition = Composition(NoNodes, recomposer)
            composition.setContent { list.value.forEach { row -> key(row.id) { Row(row, Clock.System.todayIn(TimeZone.currentSystemDefault()), Instant.parse("2026-12-12T21:00:00Z"), composed) } } }
            composed.ids.clear()

            list.value = again
            Snapshot.sendApplyNotifications()
            advanceUntilIdle()
            composition.dispose()
            recomposer.cancel()
        }
        return composed.ids
    }
}

/** Takes what CompactRow takes of a row, and notes each composition. Each parameter is read, as Compose compares only those. */
@Composable
private fun Row(row: Matchup, today: LocalDate, start: Instant, composed: Composed) {
    composed.ids += "${row.id} on $today at $start"
}

private class Composed {
    val ids = mutableListOf<String>()
}
