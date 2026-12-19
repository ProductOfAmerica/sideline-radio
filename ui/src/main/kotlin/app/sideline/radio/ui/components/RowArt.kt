package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline
import coil3.compose.AsyncImagePainter
import kotlin.math.hypot

/** The width of a team's badge on the widget's rows. */
internal val BADGE = 24.dp

/** How far the widget's away badge reaches over its home badge. */
internal val BADGE_OVERLAP = 6.dp

/** How far the second disc of a pair reaches over the first, as a share of a disc: kit.css's .pair. */
private const val PAIR_OVERLAP = 0.28f

/** The ring of the field between a pair's two discs: kit.css's 2 px box-shadow. */
private val PAIR_SEPARATOR = 2.dp

/** A logo inside its disc, as a share of the disc: kit.css's .lg img. */
private const val LOGO_IN_DISC = 0.7f

/** A logo inside its rounded square, and the square's corners, as shares of the square: kit.css's .artlogo. */
private const val LOGO_IN_SQUARE = 0.78f
private const val SQUARE_CORNER = 0.2f

/**
 * A team's logo on a white disc of [size], so a dark mark stays readable on the dark field. [image] is the size its file is
 * asked for at, which a preload must ask for too. [separated] rings it in the field's color, where it overlaps another.
 */
@Composable
fun LogoDisc(url: String?, size: Dp, modifier: Modifier = Modifier, image: Dp = ROW_LOGO, separated: Boolean = false) {
    val ground = rememberLogoGround(url)
    val separator = Sideline.colors.separator
    Box(
        modifier
            .size(size)
            .drawBehind {
                val radius = this.size.minDimension / 2
                if (separated) {
                    val ring = PAIR_SEPARATOR.toPx()
                    drawRoundRect(separator, topLeft = Offset(-ring, -ring), size = Size(this.size.width + 2 * ring, this.size.height + 2 * ring), cornerRadius = CornerRadius(radius + ring))
                }
                drawRoundRect(ground.color, cornerRadius = CornerRadius(radius))
            },
        contentAlignment = Alignment.Center,
    ) {
        ListImage(url, image, image, Modifier.size(size * LOGO_IN_DISC), onState = ground::onState)
    }
}

/** A game's two logos on discs of [size], the away team's over the home team's: as wide as a row's lead column at 30 dp. */
@Composable
fun LogoPair(home: String?, away: String?, size: Dp, modifier: Modifier = Modifier, image: Dp = ROW_LOGO) {
    Box(modifier) {
        LogoDisc(home, size, image = image)
        LogoDisc(away, size, Modifier.padding(start = size * (1 - PAIR_OVERLAP)), image = image, separated = true)
    }
}

/** A show's school logo on a white square of [size] with rounded corners: kit.css's .artlogo. */
@Composable
fun ShowLogo(url: String?, size: Dp, modifier: Modifier = Modifier) {
    val ground = rememberLogoGround(url)
    Box(
        modifier
            .size(size)
            .drawBehind { drawRoundRect(ground.color, cornerRadius = CornerRadius(this.size.minDimension * SQUARE_CORNER)) },
        contentAlignment = Alignment.Center,
    ) {
        ListImage(url, ROW_LOGO, ROW_LOGO, Modifier.size(size * LOGO_IN_SQUARE), onState = ground::onState)
    }
}

/** The two teams' logos on the widget's badge sizes, the away team's over the home team's. */
@Composable
internal fun Badges(home: String?, away: String?) {
    Box {
        LogoDisc(home, BADGE)
        LogoDisc(away, BADGE, Modifier.padding(start = BADGE - BADGE_OVERLAP), separated = true)
    }
}

/** A show's school logo, 36 dp, in as wide a place as [Badges], so its title starts where a game's does. */
@Composable
internal fun Art(url: String?) {
    Box(Modifier.width(BADGE * 2 - BADGE_OVERLAP)) { ShowLogo(url, 36.dp) }
}

/**
 * Scales an image so that its whole rectangle fits in the circle its box holds: its diagonal is the
 * box's shorter side. A square logo is drawn at about 0.7 of the circle, a wide one wider than that.
 */
internal object InsideCircle : ContentScale {
    override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor {
        val scale = minOf(dstSize.width, dstSize.height) / hypot(srcSize.width, srcSize.height)
        return ScaleFactor(scale, scale)
    }
}

/**
 * The ground of a logo: white once its image is drawn, as a dark logo (Air Force's blue) vanishes on a dark one; a dark
 * placeholder until then, and for good when there is none (a file missing at its source, or no logo at all), as an
 * empty white shape stands out. Read as the ground is drawn: an image in Coil's memory is reported before the first frame, so its
 * ground is white in that frame, and one that arrives later draws the ground again without composing anew.
 */
@Stable
internal class LogoGround {
    val color: Color get() = if (drawn) Color.White else Sideline.colors.placeholder

    private var drawn by mutableStateOf(false)

    /** For [ListImage]'s onState. */
    fun onState(state: AsyncImagePainter.State) {
        drawn = state is AsyncImagePainter.State.Success
    }
}

/** The [LogoGround] of [url]'s image: a new url's is dark until its image is drawn. */
@Composable
internal fun rememberLogoGround(url: String?): LogoGround = remember(url) { LogoGround() }
