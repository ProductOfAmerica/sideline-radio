package app.sideline.radio.playback

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import app.sideline.radio.data.api.ArgbColor
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The side of a cover in pixels: Samsung's card shows it 1040 wide on a 1080 wide screen. */
private const val SIDE = 1024

// The wash of the two teams' tones: each runs in from its own side along a CSS linear-gradient line, its tone darkened
// at the edge and again where it starts to fade, gone past FADED_AT of the line.
private val HOME_WASH = SideWash(degrees = 115.0, edgeShade = 0.92f, middleShade = 0.62f)
private val AWAY_WASH = SideWash(degrees = 295.0, edgeShade = 0.86f, middleShade = 0.55f)
private const val MIDDLE_AT = 0.34f
private const val FADED_AT = 0.62f

// A card's two tones run into each other from corner to corner, darkest where they meet: with one tone on both sides, as
// an opponent of no known color has, that is a soft shade and no stripe.
private const val CARD_DEGREES = 135.0
private const val CARD_EDGE_SHADE = 0.95f
private const val CARD_MEETING_SHADE = 0.6f
private const val CARD_HOME_TO = 0.4f
private const val CARD_AWAY_FROM = 0.6f

/** Keeps a color and drops its alpha. */
private const val CLEAR_MASK = 0x00FFFFFF

/** The app's field, under the two tones. */
private const val GROUND = 0xFF141414.toInt()

/** The app's ring between a pair's two discs, and its disc for a team with no logo. */
private const val RING = 0xD1121212.toInt()
private const val EMPTY_DISC = 0xFF2C2C2C.toInt()

/** The ring's width, and a logo's box, as shares of a disc. */
private const val RING_SHARE = 0.035f
private const val LOGO_SHARE = 0.7f

// Where the discs stand, as shares of the square's side.
private const val CENTERED_PAIR_DISC = 0.36f
private const val CENTERED_HOME_X = 0.345f
private const val CENTERED_AWAY_X = 0.655f
private const val CENTERED_SINGLE_DISC = 0.5f

// Over and under the middle 41 percent of the square, all of it that One UI's notification shows (1040 by 430 px, Galaxy
// A16), so that no disc lies under the card's title, bar or buttons there.
private const val CARD_DISC = 0.24f
private const val CARD_HOME_X = 0.3f
private const val CARD_AWAY_X = 0.7f
private const val CARD_TOP_Y = 0.165f
private const val CARD_BOTTOM_Y = 0.835f

// A notification's large icon is small, so its discs take most of it.
private const val ICON_PAIR_DISC = 0.56f
private const val ICON_HOME_X = 0.3f
private const val ICON_AWAY_X = 0.7f
private const val ICON_SINGLE_DISC = 0.8f
private const val MIDDLE = 0.5f

/** A disc on a cover, its middle and its width as shares of the square's side. */
internal data class DiscPlace(val centerX: Float, val centerY: Float, val diameter: Float)

/** One team as it is drawn: its toned color and its logo, or null when it has none. */
internal data class DrawnTeam(val tone: ArgbColor, val logo: Bitmap?)

/** Where the discs of a cover laid out as [layout] stand, the home team's first: two of them for a [pair]. */
internal fun discPlaces(layout: CoverLayout, pair: Boolean): List<DiscPlace> = when (layout) {
    CoverLayout.Centered -> if (pair) {
        pairAt(homeX = CENTERED_HOME_X, awayX = CENTERED_AWAY_X, centerY = MIDDLE, diameter = CENTERED_PAIR_DISC)
    } else {
        listOf(DiscPlace(centerX = MIDDLE, centerY = MIDDLE, diameter = CENTERED_SINGLE_DISC))
    }

    CoverLayout.Card -> cardPlaces(pair)

    CoverLayout.Icon -> if (pair) {
        pairAt(homeX = ICON_HOME_X, awayX = ICON_AWAY_X, centerY = MIDDLE, diameter = ICON_PAIR_DISC)
    } else {
        listOf(DiscPlace(centerX = MIDDLE, centerY = MIDDLE, diameter = ICON_SINGLE_DISC))
    }
}

/**
 * The square picture of [home] and [away] laid out as [layout]: their tones meeting, their logos on white discs, the
 * away team's over the home team's. With no [away], the one school's tone on both sides and its one disc.
 */
internal fun drawCover(layout: CoverLayout, home: DrawnTeam, away: DrawnTeam?): Bitmap {
    val bitmap = createBitmap(SIDE, SIDE)
    val canvas = Canvas(bitmap)
    canvas.drawColor(GROUND)
    val awayTone = (away ?: home).tone
    if (layout == CoverLayout.Card) {
        canvas.drawMeeting(home = home.tone, away = awayTone)
    } else {
        // The home side last, so that it lies over the away side, as CSS draws its first background on top.
        canvas.drawTone(awayTone, AWAY_WASH)
        canvas.drawTone(home.tone, HOME_WASH)
    }
    val teams = listOfNotNull(home, away)
    // A card's discs stand apart, with no edge of one over the other to set off.
    val overlap = layout != CoverLayout.Card
    discPlaces(layout, pair = away != null).zip(teams).forEachIndexed { index, (place, team) -> canvas.drawDisc(place, team.logo, separated = overlap && index > 0) }
    return bitmap
}

/** A card's discs: the home team's at the top and, for a [pair], the away team's at the bottom, each to its own side. */
private fun cardPlaces(pair: Boolean): List<DiscPlace> {
    if (!pair) return listOf(DiscPlace(centerX = MIDDLE, centerY = CARD_TOP_Y, diameter = CARD_DISC))
    val home = DiscPlace(centerX = CARD_HOME_X, centerY = CARD_TOP_Y, diameter = CARD_DISC)
    return listOf(home, home.copy(centerX = CARD_AWAY_X, centerY = CARD_BOTTOM_Y))
}

private fun pairAt(homeX: Float, awayX: Float, centerY: Float, diameter: Float): List<DiscPlace> = listOf(homeX, awayX).map { centerX -> DiscPlace(centerX = centerX, centerY = centerY, diameter = diameter) }

private fun Canvas.drawTone(tone: ArgbColor, side: SideWash) {
    val middle = shaded(tone, side.middleShade)
    // Clear in the middle's own color, so that the fade does not pass through another.
    drawAlong(side.degrees, intArrayOf(shaded(tone, side.edgeShade), middle, middle and CLEAR_MASK), floatArrayOf(0f, MIDDLE_AT, FADED_AT))
}

private fun Canvas.drawMeeting(home: ArgbColor, away: ArgbColor) = drawAlong(
    CARD_DEGREES,
    intArrayOf(shaded(home, CARD_EDGE_SHADE), shaded(home, CARD_MEETING_SHADE), shaded(away, CARD_MEETING_SHADE), shaded(away, CARD_EDGE_SHADE)),
    floatArrayOf(0f, CARD_HOME_TO, CARD_AWAY_FROM, 1f),
)

/** Fills this with a gradient of [colors] at [stops] along the CSS gradient line of [degrees]. */
private fun Canvas.drawAlong(degrees: Double, colors: IntArray, stops: FloatArray) {
    // See https://www.w3.org/TR/css-images-3/#linear-gradient-syntax for the gradient line's length and direction.
    val radians = Math.toRadians(degrees)
    val acrossX = sin(radians).toFloat()
    val acrossY = -cos(radians).toFloat()
    val half = (abs(acrossX) + abs(acrossY)) * SIDE / 2
    val center = SIDE / 2f
    val shader = LinearGradient(
        center - acrossX * half,
        center - acrossY * half,
        center + acrossX * half,
        center + acrossY * half,
        colors,
        stops,
        Shader.TileMode.CLAMP,
    )
    drawPaint(Paint(Paint.DITHER_FLAG).apply { this.shader = shader })
}

private fun shaded(tone: ArgbColor, shade: Float): Int = Color.rgb(
    (Color.red(tone.argb) * shade).roundToInt(),
    (Color.green(tone.argb) * shade).roundToInt(),
    (Color.blue(tone.argb) * shade).roundToInt(),
)

/** A white disc with [logo] fitted into it, or the app's empty disc with none; ringed when [separated] from the one under it. */
private fun Canvas.drawDisc(place: DiscPlace, logo: Bitmap?, separated: Boolean) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val centerX = place.centerX * SIDE
    val centerY = place.centerY * SIDE
    val diameter = place.diameter * SIDE
    if (separated) {
        paint.color = RING
        drawCircle(centerX, centerY, diameter * (MIDDLE + RING_SHARE), paint)
    }
    paint.color = if (logo == null) EMPTY_DISC else Color.WHITE
    drawCircle(centerX, centerY, diameter / 2, paint)
    if (logo == null) return
    val scale = diameter * LOGO_SHARE / maxOf(logo.width, logo.height)
    val width = logo.width * scale
    val height = logo.height * scale
    paint.color = Color.BLACK
    drawBitmap(logo, null, RectF(centerX - width / 2, centerY - height / 2, centerX + width / 2, centerY + height / 2), paint)
}

/** One side's wash: the CSS angle of its gradient line, and how dark its tone is at the edge and in the middle. */
private data class SideWash(val degrees: Double, val edgeShade: Float, val middleShade: Float)
