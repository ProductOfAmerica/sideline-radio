package app.sideline.radio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.ui.Frames
import app.sideline.radio.ui.NoNodes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

private val HOME = Scored(home = true, away = false)
private val AWAY = Scored(home = false, away = true)
private val BOTH = Scored(home = true, away = true)

private val SPLIT = gameWash(home = ArgbColor(0xFF990000.toInt()), away = ArgbColor(0xFF0051BA.toInt()))

@OptIn(ExperimentalCoroutinesApi::class)
class ScoreEventTest {

    @After
    fun offMain() = Dispatchers.resetMain()

    @Test
    fun `a side has scored when the same game's current score goes up, one side or both`() {
        assertEquals(HOME, scored(before = score("10-8"), after = score("12-8")))
        assertEquals(AWAY, scored(before = score("10-8"), after = score("10-11")))
        assertEquals(BOTH, scored(before = score("10-8"), after = score("12-11")))
        // A number that goes down beside one that goes up is corrected, not scored.
        assertEquals(AWAY, scored(before = score("10-8"), after = score("9-11")))
    }

    @Test
    fun `no other change of a score is an event`() {
        val before = score("10-8")

        assertNull("the first score shown", scored(before = null, after = before))
        assertNull("a start time that turns into a score", scored(before = null, after = score("0-0")))
        assertNull("a score no longer shown", scored(before = before, after = null))
        assertNull("another game in the same place", scored(before = before, after = score("12-8", game = "other")))
        assertNull("a correction", scored(before = before, after = score("9-8")))
        assertNull("the same score again", scored(before = before, after = before))
        assertNull("held to current, a catch-up", scored(before = score("10-8", ScoreState.Held("2nd")), after = score("14-8")))
        assertNull("current to held", scored(before = before, after = score("12-8", ScoreState.Held("2nd"))))
        assertNull("a final", scored(before = before, after = score("12-8", ScoreState.Final)))
        assertNull("as of a past moment", scored(before = before, after = score("12-8", ScoreState.AsOf(Instant.parse("2026-12-12T19:45:00Z")))))
        assertNull("back from a past moment", scored(before = score("10-8", ScoreState.AsOf(Instant.parse("2026-12-12T19:45:00Z"))), after = score("12-8")))
        assertNull("not a number", scored(before = before, after = score("W-8")))
        assertNull("from not a number", scored(before = score("-8"), after = score("2-8")))
    }

    @Test
    fun `a side that scores flashes its edge, and a change of game, a catch-up and a correction do not`() = screen {
        assertNull(show(score("10-8")))
        assertEquals(HOME, show(score("12-8")))
        assertNull(show(score("20-18", game = "other")))
        assertNull(show(score("20-18", ScoreState.Held("2nd"), game = "other")))
        assertNull(show(score("24-18", game = "other")))
        assertNull(show(score("23-18", game = "other")))
        assertEquals(AWAY, show(score("23-21", game = "other")))
        assertEquals(BOTH, show(score("25-24", game = "other")))
    }

    @Test
    fun `what changed while the screen was away is no event, and what changes after it is back is`() = screen {
        show(score("10-8"))

        lifecycle.currentState = Lifecycle.State.CREATED
        assertNull(show(score("14-8")))
        lifecycle.currentState = Lifecycle.State.STARTED
        assertNull(show(score("14-8")))

        assertEquals(HOME, show(score("16-8")))
    }

    @Test
    fun `a screen that comes back with an unchanged score still flashes for the next one`() = screen {
        show(score("10-8"))

        lifecycle.currentState = Lifecycle.State.CREATED
        show(score("10-8"))
        lifecycle.currentState = Lifecycle.State.STARTED
        show(score("10-8"))

        assertEquals(AWAY, show(score("10-9")))
    }

    @Test
    fun `digits roll for a play just heard or a correction of one, not for a catch-up or a screen coming back`() {
        var rolls = false
        screen({ rolls = isJustHeard(score.value) }) {
            fun rollsFor(next: ShownScore): Boolean {
                show(next)
                return rolls
            }

            assertEquals("the first score shown", false, rollsFor(score("58-51")))
            assertEquals("a score", true, rollsFor(score("60-51")))
            assertEquals("a correction", true, rollsFor(score("60-49")))
            assertEquals("current to held", false, rollsFor(score("60-49", ScoreState.Held("2nd"))))
            assertEquals("held to current, a catch-up", false, rollsFor(score("64-55")))
            assertEquals("another game in the same place", false, rollsFor(score("20-18", game = "other")))

            lifecycle.currentState = Lifecycle.State.CREATED
            assertEquals("while away", false, rollsFor(score("24-18", game = "other")))
            lifecycle.currentState = Lifecycle.State.STARTED
            show(score("24-18", game = "other"))
            assertEquals("the next one", true, rollsFor(score("29-18", game = "other")))
        }
    }

    @Test
    fun `what the feed showed when the screen was left does not roll into what it shows on return`() {
        var rolls = false
        screen({ rolls = isJustHeard(score.value) }) {
            show(score("58-51"))

            lifecycle.currentState = Lifecycle.State.CREATED
            test.advanceUntilIdle()
            score.value = score("64-55")
            lifecycle.currentState = Lifecycle.State.STARTED
            Snapshot.sendApplyNotifications()
            test.advanceUntilIdle()

            assertEquals(false, rolls)
        }
    }

    /** The score [numbers] writes home first, "10-8". */
    @Test
    fun `the player's page ticks once for a change that scores, and not for a catch-up, a correction or a page not watched`() {
        val felt = mutableListOf<HapticFeedbackType>()
        var watched = true
        val haptics = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                felt += hapticFeedbackType
            }
        }
        screen({ CompositionLocalProvider(LocalHapticFeedback provides haptics) { ScoreTick(score.value, watched = { watched }) } }) {
            show(score("10-8"))
            show(score("13-11"))
            assertEquals(listOf(HapticFeedbackType.SegmentTick), felt)

            show(score("12-11"))
            show(score("12-11", ScoreState.Held("2nd")))
            show(score("17-11"))
            assertEquals(1, felt.size)

            watched = false
            show(score("19-11"))
            assertEquals(1, felt.size)

            watched = true
            show(score("19-14"))
            assertEquals(2, felt.size)
        }
    }

    private fun score(numbers: String, state: ScoreState = ScoreState.Current("9:55 - 1st"), game: String = "game") = ShownScore(game, home = numbers.substringBefore('-'), away = numbers.substringAfter('-'), state = state)

    /** [steps] on a screen that shows [content], started, and composed with no UI. */
    private fun screen(content: @Composable Screen.() -> Unit = { flash = rememberScoreFlash(score.value, FlashSurface.Screen) }, steps: Screen.() -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val screen = Screen(this)
        val recomposer = Recomposer(coroutineContext)
        val running = launch(Frames(screen::drawn)) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(NoNodes, recomposer)
        composition.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides screen.owner) { screen.content() }
        }
        advanceUntilIdle()
        screen.steps()
        composition.dispose()
        recomposer.cancel()
        running.cancel()
    }

    private class Started : LifecycleOwner {
        override val lifecycle: LifecycleRegistry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.STARTED }
    }

    private class Screen(val test: TestScope) {
        val owner = Started()
        val lifecycle = owner.lifecycle
        val score = mutableStateOf<ShownScore?>(null)
        var flash: ScoreFlash? = null
        private var home = false
        private var away = false

        fun drawn() {
            val wash = flash?.over(SPLIT) as? Wash.Edges ?: return
            if (wash.left != SPLIT.left) home = true
            if (wash.right != SPLIT.right) away = true
        }

        /** Shows [next] until nothing moves any more, and gives the sides whose edges swelled meanwhile; null for neither. */
        fun show(next: ShownScore?): Scored? {
            home = false
            away = false
            score.value = next
            Snapshot.sendApplyNotifications()
            test.advanceUntilIdle()
            return if (home || away) Scored(home, away) else null
        }
    }
}
