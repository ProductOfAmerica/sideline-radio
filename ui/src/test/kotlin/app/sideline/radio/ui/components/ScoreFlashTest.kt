package app.sideline.radio.ui.components

import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.luminance
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.ui.FRAME
import app.sideline.radio.ui.Frames
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

private val SPLIT = gameWash(home = ArgbColor(0xFF990000.toInt()), away = ArgbColor(0xFF0051BA.toInt()))

private val HOME_SCORES = Scored(home = true, away = false)

/** A frame about half way down the first flash. */
private const val HALF_WAY_DOWN = 50

class ScoreFlashTest {

    @Test
    fun `a scoring side's edge swells to its peak in about 120 ms, falls back over about 900, and leaves the other be`() {
        val flash = ScoreFlash(FlashSurface.Screen)
        val drawn = mutableListOf<Wash.Edges>()
        val frames = Frames { drawn += flash.over(SPLIT) as Wash.Edges }

        runBlocking(frames) { flash.swell(HOME_SCORES) }

        val lefts = drawn.map { it.left.luminance() }
        val atPeak = frameTime(lefts.indexOf(lefts.max()))
        assertTrue("at its peak after $atPeak", atPeak in 110.milliseconds..150.milliseconds)
        assertTrue("back after ${frames.elapsed}", frames.elapsed in 1000.milliseconds..1080.milliseconds)
        assertEquals(SPLIT, drawn.last())
        assertEquals(List(drawn.size) { SPLIT.right }, drawn.map { it.right })
    }

    @Test
    fun `a second score during a flash starts it again from where it is`() {
        val flash = ScoreFlash(FlashSurface.Screen)
        val lefts = mutableListOf<Float>()
        var again: CoroutineScope? = null
        var secondAt = 0
        val frames = Frames {
            lefts += (flash.over(SPLIT) as Wash.Edges).left.luminance()
            again?.takeIf { lefts.size == HALF_WAY_DOWN }?.let { scope ->
                secondAt = lefts.lastIndex
                scope.launch { flash.swell(HOME_SCORES) }
            }
        }

        runBlocking(frames) {
            again = this
            flash.swell(HOME_SCORES)
        }

        val atSecond = lefts[secondAt]
        val rest = SPLIT.left.luminance()
        val after = lefts.drop(secondAt)
        val secondPeak = after.indexOf(after.max())
        assertTrue("part way down at the second score, $atSecond", atSecond > rest && atSecond < lefts.max())
        // One frame may still fall before the second swell starts; it never goes back toward rest.
        assertTrue("from where it was, $atSecond, not from rest: $after", after.take(secondPeak + 1).min() > rest + (atSecond - rest) * 0.8f)
        assertEquals(lefts.max(), after.max(), 0.001f)
        assertEquals(rest, lefts.last(), 0f)
    }

    @Test
    fun `with animations off nothing flashes`() {
        val flash = ScoreFlash(FlashSurface.Screen)
        val frames = Frames()
        val off = object : MotionDurationScale {
            override val scaleFactor = 0f
        }

        runBlocking(frames + off) { flash.swell(Scored(home = true, away = true)) }

        assertEquals(Duration.ZERO, frames.elapsed)
        assertEquals(SPLIT, flash.over(SPLIT))
    }

    @Test
    fun `one school's wash does not flash`() {
        val flash = ScoreFlash(FlashSurface.Screen)
        val school = schoolWash(ArgbColor(0xFF990000.toInt()))
        val drawn = mutableSetOf<Wash>()

        runBlocking(Frames { drawn += flash.over(school) }) { flash.swell(Scored(home = true, away = true)) }

        assertEquals(setOf<Wash>(school), drawn)
    }

    private fun frameTime(frame: Int): Duration = FRAME * (frame + 1)
}
