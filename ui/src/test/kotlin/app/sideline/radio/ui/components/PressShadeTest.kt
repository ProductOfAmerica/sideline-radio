package app.sideline.radio.ui.components

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.ui.FRAME
import app.sideline.radio.ui.Frames
import app.sideline.radio.ui.player.contrastRatio
import app.sideline.radio.ui.player.miniPlayerPalette
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

/** How long the shade takes to go, as [PressShade] sets it. */
private val FADE = 180.milliseconds

/** What a press must reach against the ground at rest to be seen. */
private const val PRESSED_CONTRAST = 1.3f

class PressShadeTest {

    private val press = PressInteraction.Press(Offset.Zero)

    @Test
    fun `a tap whose press and release arrive together is drawn whole, then fades out`() {
        val shade = PressShade()
        val drawn = mutableListOf<Float>()
        val frames = Frames { drawn += shade.strength }

        runBlocking(frames) {
            shade.take(press, scope = this)
            shade.take(PressInteraction.Release(press), scope = this)
            assertEquals(1f, shade.strength)
        }

        assertEquals(1f, drawn.first())
        assertEquals(0f, drawn.last())
        assertEquals(drawn.sortedDescending(), drawn)
        // It ends on the first frame at or past the fade's length, one frame after the one it started on.
        assertTrue("faded in ${frames.elapsed}", frames.elapsed in FADE..FADE + FRAME * 2)
    }

    @Test
    fun `with the system's animations off, a quick tap holds the shade for the fade's length`() {
        val shade = PressShade()
        val off = object : MotionDurationScale {
            override val scaleFactor = 0f
        }

        runBlocking(Frames() + off) {
            shade.take(press, scope = this)
            shade.take(PressInteraction.Release(press), scope = this)
            delay(FADE / 2)
            assertEquals(1f, shade.strength)
        }

        assertEquals(0f, shade.strength)
    }

    @Test
    fun `a press during a fade is there at once again`() {
        val shade = PressShade()

        runBlocking(Frames()) {
            shade.take(press, scope = this)
            shade.take(PressInteraction.Cancel(press), scope = this)
            shade.take(PressInteraction.Press(Offset.Zero), scope = this)
            assertEquals(1f, shade.strength)
        }

        assertEquals(1f, shade.strength)
    }

    @Test
    fun `hover and focus hold a shade a keyboard sees, weaker than a press, which a release falls back to`() {
        val focus = FocusInteraction.Focus()
        val focused = settled(focus)
        assertTrue("focused at $focused", focused > 0.5f && focused < 1f)
        assertEquals(focused, settled(HoverInteraction.Enter()))
        assertEquals(1f, settled(focus, press))
        assertEquals(focused, settled(focus, press, PressInteraction.Release(press)))
        assertEquals(0f, settled(focus, FocusInteraction.Unfocus(focus)))
    }

    @Test
    fun `a drag draws nothing, and a release whose press was never seen takes nothing away`() {
        assertEquals(0f, settled(DragInteraction.Start()))
        assertEquals(1f, settled(PressInteraction.Release(PressInteraction.Press(Offset.Zero)), press))
    }

    @Test
    fun `a cleared shade, as a reused row's, shows nothing and forgets what was held`() {
        val shade = PressShade()

        runBlocking(Frames()) {
            shade.take(press, scope = this)
            shade.clear()
            assertEquals(0f, shade.strength)
            shade.take(PressInteraction.Release(press), scope = this)
        }

        assertEquals(0f, shade.strength)
    }

    @Test
    fun `a keyboard's focus is ringed for as long as it stays, and a press is not`() {
        val shade = PressShade()
        val focus = FocusInteraction.Focus()
        runBlocking(Frames()) {
            shade.take(press, scope = this)
            assertFalse(shade.focused)
            shade.take(focus, scope = this)
            assertTrue(shade.focused)
            shade.take(FocusInteraction.Unfocus(focus), scope = this)
        }

        assertFalse(shade.focused)
    }

    @Test
    fun `the shade is seen over every ground it is drawn on, light on the dark ones and dark on white`() {
        val colors = Sideline.colors
        val schools = listOf(
            // The school list's hardest to see a press on, as of 2026-12-22.
            0xFFEA002A,
            0xFF01274C, 0xFF880000, 0xFFC9001F, 0xFF00693E, 0xFFB54D00, 0xFF3DA1ED,
            0xFFF1B300, 0xFFFFD200, 0xFFFFBD00, 0xFFFF8800, 0xFFCCFF00, 0xFFFFFFFF, 0xFF000000,
        ).map { ArgbColor(it.toInt()) } + null
        val washes = schools.flatMap { home -> schools.map { away -> gameWash(home = home, away = away) } }.flatMap { listOf(it.left, it.right) }
        val chosenSegment = colors.segmentChosen.compositeOver(colors.segment.compositeOver(colors.field))
        for (ground in listOf(colors.field, colors.sheet, colors.panel, colors.inner, colors.toast, chosenSegment) + washes) {
            assertSeen(shade = colors.press, ground = ground)
        }
        for (palette in schools.map { miniPlayerPalette(home = it, away = null) }) {
            assertSeen(shade = palette.press, ground = palette.start)
        }
        assertSeen(shade = colors.pressOnButton, ground = colors.button)
        assertSeen(shade = colors.pressOnButton, ground = colors.segmentOn)
    }

    private fun assertSeen(shade: Color, ground: Color) {
        val contrast = contrastRatio(first = shade.compositeOver(ground), second = ground)
        assertTrue("$contrast to 1 on $ground", contrast >= PRESSED_CONTRAST)
    }

    /** The strength a shade comes to rest at once all of [interactions] have happened. */
    private fun settled(vararg interactions: Interaction): Float {
        val shade = PressShade()
        runBlocking(Frames()) { interactions.forEach { shade.take(it, scope = this) } }
        return shade.strength
    }
}
