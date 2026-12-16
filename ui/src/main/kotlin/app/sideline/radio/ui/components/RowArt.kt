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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline
import coil3.compose.AsyncImagePainter

/** The width of a team's badge on a row, as the widget's rows draw it too. */
internal val BADGE = 24.dp

/** How far the away badge's edge reaches over the home badge's. */
internal val BADGE_OVERLAP = 6.dp

/** The two teams' logos, each on a round badge, the away team's over the home team's. */
@Composable
internal fun Badges(home: String?, away: String?) {
    Box {
        LogoDisc(home, BADGE)
        LogoDisc(away, BADGE, Modifier.padding(start = BADGE - BADGE_OVERLAP))
    }
}

/** A logo on a disc of [size], on its [LogoGround], for a team's logo on a row, a tile or a card. */
@Composable
internal fun LogoDisc(url: String?, size: Dp, modifier: Modifier = Modifier) {
    val ground = rememberLogoGround(url)
    Box(modifier.size(size).ringed(ground::color), contentAlignment = Alignment.Center) {
        // Unclipped (see Round.kt), so scaled to stay inside the ring; the rows' logo files.
        ListImage(url, ROW_LOGO, ROW_LOGO, Modifier.size(size - 3.dp), contentScale = InsideCircle, onState = ground::onState)
    }
}

/** A show's school logo, on a rounded square with 7 dp corners on its [LogoGround], in as wide a place as [Badges], so its title starts where a game's does. */
@Composable
internal fun Art(url: String?) {
    val ground = rememberLogoGround(url)
    Box(Modifier.width(BADGE * 2 - BADGE_OVERLAP)) {
        Box(Modifier.size(36.dp).ringed(ground::color, corner = 7.dp), contentAlignment = Alignment.Center) {
            // Inset enough that its corners stay inside the rounded ones.
            ListImage(url, ROW_LOGO, ROW_LOGO, Modifier.size(ROW_LOGO), onState = ground::onState)
        }
    }
}

/**
 * The ground of a logo: white once its image is drawn, as a dark logo (Air Force's blue) vanishes on a dark one; the
 * rows' dark one until then, and for good when there is none (a file missing at its source, or no logo at all), as an
 * empty white shape stands out. Read as the ground is drawn: an image in Coil's memory is reported before the first frame, so its
 * ground is white in that frame, and one that arrives later draws the ground again without composing anew.
 */
@Stable
internal class LogoGround {
    val color: Color get() = if (drawn) Sideline.colors.ink else Sideline.colors.inner

    private var drawn by mutableStateOf(false)

    /** For [ListImage]'s onState. */
    fun onState(state: AsyncImagePainter.State) {
        drawn = state is AsyncImagePainter.State.Success
    }
}

/** The [LogoGround] of [url]'s image: a new url's is dark until its image is drawn. */
@Composable
internal fun rememberLogoGround(url: String?): LogoGround = remember(url) { LogoGround() }
