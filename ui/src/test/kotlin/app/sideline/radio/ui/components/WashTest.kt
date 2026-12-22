package app.sideline.radio.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Crew
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.data.Side
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.ui.player.contrastRatio
import app.sideline.radio.ui.theme.Sideline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TEXT_CONTRAST = 4.5f

/** What a color stored in 8 bits a channel may round a ratio by. */
private const val ROUNDING = 0.03f

/** An edge this many times lighter is seen to swell. */
private const val MIN_SWELL = 1.4f

/** The hues a wash's tone is brightest in, and two school golds. */
private val BRIGHTEST = listOf(0xFFFFFF00, 0xFF00FFFF, 0xFF00FF00, 0xFFFFD200, 0xFFF1B300, 0xFF3DA1ED, 0xFF808080).map { ArgbColor(it.toInt()) }

class WashTest {

    @Test
    fun `white ink and on-air green keep their contrast on both edges of every school's and game's wash`() {
        val colorsToCheck = listOf(
            0xFF01274C.toInt(), // Michigan navy
            0xFF880000.toInt(), // Oklahoma crimson
            0xFF00693E.toInt(), // Dartmouth green
            0xFFB54D00.toInt(), // Texas burnt orange
            0xFF3DA1ED.toInt(), // Sky blue
            0xFFF1B300.toInt(), // Athletic gold
            0xFFFFD200.toInt(), // Bright yellow
            0xFFFFFFFF.toInt(), // Pure white
        ).map(::ArgbColor) + null
        val washes = colorsToCheck.map(::schoolWash) + colorsToCheck.map { away -> gameWash(home = ArgbColor(0xFF990000.toInt()), away = away) }
        for (edge in washes.flatMap { listOf(it.left, it.right) }) {
            val inkContrast = contrastRatio(first = Sideline.colors.ink, second = edge)
            val onAirContrast = contrastRatio(first = Sideline.colors.onAir, second = edge)
            assertTrue("white ink contrast >= 7:1 on $edge (got $inkContrast)", inkContrast >= 7f)
            assertTrue("onAir green contrast >= 3:1 on $edge (got $onAirContrast)", onAirContrast >= 3f)
        }
    }

    @Test
    fun `muted ink keeps 3 to 1 on the wash of every school the baseline captured, where secondary falls short on gold`() {
        // The school list's colors on 2026-12-12: Indiana, Milwaukee's gold, Iowa's yellow, Providence's black and
        // Omaha's near black; Akron gives none.
        val captured = listOf(0xFF990000, 0xFFFFBD00, 0xFFFFD200, 0xFF000000, 0xFF0A0A0A).map { ArgbColor(it.toInt()) } + null
        for (color in captured) {
            val muted = contrastRatio(first = Sideline.colors.mutedOnWash, second = schoolWash(color).left)
            assertTrue("muted ink contrast >= 3:1 for $color (got $muted)", muted >= 3f)
        }
        val secondaryOnGold = contrastRatio(first = Sideline.colors.secondary, second = schoolWash(ArgbColor(0xFFFFBD00.toInt())).left)
        assertTrue("secondary on Milwaukee's wash (got $secondaryOnGold)", secondaryOnGold < 3f)
    }

    @Test
    fun `a crimson school's strong edge is the mockup's, lifted rather than browned`() {
        // kit.js draws Wisconsin's #A00000 as tone() rgb(184, 0, 0) at 0.62 over the field: rgb(122, 8, 8).
        assertRgb(red = 122, green = 8, blue = 8, color = schoolWash(ArgbColor(0xFFA00000.toInt())).left)
    }

    @Test
    fun `one school washes from both edges, the second fainter`() {
        val wash = schoolWash(ArgbColor(0xFF990000.toInt()))
        assertTrue("left ${wash.left} stronger than right ${wash.right}", wash.left.luminance() > wash.right.luminance())
        assertTrue("right ${wash.right} lighter than the field", wash.right.luminance() > Sideline.colors.field.luminance())
    }

    @Test
    fun `a fully saturated color washes, though its saturation rounds past 1`() {
        // Charlotte's green, whose saturation comes to 1.0000001 in floats.
        val tone = washTone(ArgbColor(0xFF005035.toInt()))
        assertTrue("$tone", tone.green > tone.red && tone.green > tone.blue)
    }

    @Test
    fun `a black, grey or colorless school washes in the neutral grey, as one with no color`() {
        // Providence's black and Omaha's near black in the school list on 2026-12-12.
        val none = schoolWash(null)
        for (colorless in listOf(0xFF000000, 0xFF0A0A0A, 0xFF808080, 0xFFFFFFFF)) {
            assertEquals(none, schoolWash(ArgbColor(colorless.toInt())))
        }
        assertTrue("the neutral wash ${none.left} lighter than the field", none.left.luminance() > Sideline.colors.field.luminance())
    }

    @Test
    fun `a game with one side's color unknown rests as that school's wash, and a colorless side is grey`() {
        val crimson = ArgbColor(0xFF990000.toInt())
        assertEquals(schoolWash(crimson), gameWash(home = crimson, away = null).copy(teams = null))
        assertEquals(schoolWash(crimson), gameWash(home = null, away = crimson).copy(teams = null))
        // Each side still has a tone to swell toward as it scores: its own color, or grey.
        assertEquals(TeamTones(home = washTone(crimson), away = washTone(null)), gameWash(home = crimson, away = null).teams)
        assertEquals(TeamTones(home = washTone(null), away = washTone(crimson)), gameWash(home = null, away = crimson).teams)
        val withBlack = gameWash(home = crimson, away = ArgbColor(0xFF000000.toInt()))
        assertEquals(gameWash(home = crimson, away = ArgbColor(0xFF808080.toInt())).right, withBlack.right)
        assertEquals(schoolWash(crimson).left, withBlack.left)
    }

    @Test
    fun `the away side takes a calling crew's school color, else its school's from the school list`() {
        val home = ArgbColor(0xFF990000.toInt())
        val blue = ArgbColor(0xFF0051BA.toInt())
        val green = ArgbColor(0xFF00693E.toInt())
        val row = game(home, awaySchoolId = 7)

        assertEquals(gameWash(home = home, away = blue), matchupWash(row, schoolColors = mapOf(7 to blue)))
        assertEquals(gameWash(home = home, away = null), matchupWash(row, schoolColors = emptyMap()))
        val called = row.copy(crews = listOf(Crew("crew", label = null, school = School(id = "oas-9", name = "Tulane", fullName = "Tulane University", logoUrl = null, color = green), BroadcastStatus.OnAir(null), null)))
        assertEquals(gameWash(home = home, away = green), matchupWash(called, schoolColors = mapOf(7 to blue)))
    }

    @Test
    fun `at the peak of a flash muted ink keeps 4 and a half to 1 where it stands, or what it has at rest`() {
        for ((surface, wash) in FlashSurface.entries.flatMap { surface -> BRIGHTEST.map { school -> surface to gameWash(home = school, away = school) } }) {
            val teams = checkNotNull(wash.teams)
            val peak = wash.copy(
                left = swollenEdge(rest = wash.left, tone = teams.home, surface = surface, level = 1f),
                right = swollenEdge(rest = wash.right, tone = teams.away, surface = surface, level = 1f),
            )
            for (spot in nearestText(surface)) {
                val rest = contrastRatio(first = Sideline.colors.mutedOnWash, second = drawn(wash, surface, spot))
                val flashed = contrastRatio(first = Sideline.colors.mutedOnWash, second = drawn(peak, surface, spot))
                assertTrue("$flashed at $spot of $surface, $rest at rest, for $teams", flashed >= minOf(TEXT_CONTRAST, rest) - ROUNDING)
            }
        }
    }

    @Test
    fun `the brightest schools still swell on Live and the player, and the dimmer ones on the sheet too`() {
        val gold = ArgbColor(0xFFFFD200.toInt())
        val crimson = ArgbColor(0xFF990000.toInt())

        assertTrue(swells(gold, FlashSurface.Screen) > MIN_SWELL)
        assertTrue(swells(crimson, FlashSurface.Screen) > MIN_SWELL)
        assertTrue(swells(crimson, FlashSurface.Sheet) > MIN_SWELL)
    }

    /** How many times lighter [school]'s edge is at the peak of its flash on [surface] than at rest. */
    private fun swells(school: ArgbColor, surface: FlashSurface): Float {
        val wash = gameWash(home = school, away = school)
        val peak = swollenEdge(rest = wash.left, tone = checkNotNull(wash.teams).home, surface = surface, level = 1f)
        return peak.luminance() / wash.left.luminance()
    }

    /**
     * Where quiet text stands nearest each edge on a 400 dp phone: the line under the teams' names, 20 dp in, at its
     * highest under the status bar.
     */
    private fun nearestText(surface: FlashSurface): List<Offset> = when (surface) {
        FlashSurface.Screen -> listOf(Offset(x = 20f, y = 233f), Offset(x = 380f, y = 233f))
        FlashSurface.Sheet -> listOf(Offset(x = 20f, y = 134f), Offset(x = 380f, y = 134f))
    }

    /**
     * What [wash] shows at [spot], in dp, of [surface]'s wash across a 400 dp phone, by the mockup's CSS: the two sides'
     * linear gradients over the surface's ground, and the ground again fading in from 30 percent down.
     */
    private fun drawn(wash: Wash.Edges, surface: FlashSurface, spot: Offset): Color {
        val height = when (surface) {
            FlashSurface.Screen -> 420f
            FlashSurface.Sheet -> 340f
        }
        val area = Size(400f, height)
        val right = blend(ground = surface.ground, color = wash.right, alpha = share(area, spot, degrees = 260.0, reach = 0.52f))
        val both = blend(ground = right, color = wash.left, alpha = share(area, spot, degrees = 100.0, reach = 0.58f))
        return blend(ground = both, color = surface.ground, alpha = ((spot.y / height - 0.3f) / 0.7f).coerceIn(0f, 1f))
    }

    // See https://www.w3.org/TR/css-images-3/#linear-gradient-syntax for the gradient line.
    private fun share(area: Size, spot: Offset, degrees: Double, reach: Float): Float {
        val direction = Offset(x = sin(Math.toRadians(degrees)).toFloat(), y = -cos(Math.toRadians(degrees)).toFloat())
        val length = abs(area.width * direction.x) + abs(area.height * direction.y)
        val from = spot - (area.center - direction * (length / 2))
        return 1 - ((from.x * direction.x + from.y * direction.y) / (length * reach)).coerceIn(0f, 1f)
    }

    private fun blend(ground: Color, color: Color, alpha: Float): Color = Color(
        red = ground.red + (color.red - ground.red) * alpha,
        green = ground.green + (color.green - ground.green) * alpha,
        blue = ground.blue + (color.blue - ground.blue) * alpha,
    )

    private fun assertRgb(red: Int, green: Int, blue: Int, color: Color) {
        val actual = listOf(color.red, color.green, color.blue).map { (it * 255).roundToInt() }
        assertTrue("rgb($red, $green, $blue) within 1 of $actual", actual.zip(listOf(red, green, blue)).all { (drawn, wanted) -> abs(drawn - wanted) <= 1 })
    }

    private fun game(home: ArgbColor, awaySchoolId: Int): Matchup = Matchup(
        id = "row",
        title = "Indiana vs. Tulane",
        home = Side("Indiana", logoUrl = null, score = null),
        away = Side("Tulane", logoUrl = null, score = null, schoolId = awaySchoolId),
        sport = null,
        status = BroadcastStatus.OnAir(null),
        streamUrl = null,
        sourceUids = emptyList(),
        genderedSport = null,
        conference = null,
        school = School(id = "oas-1", name = "Indiana", fullName = "Indiana University", logoUrl = null, color = home),
        crew = "Indiana crew",
        game = null,
        crews = emptyList(),
        carriesGame = true,
        feedKey = null,
        gameScore = null,
    )
}
