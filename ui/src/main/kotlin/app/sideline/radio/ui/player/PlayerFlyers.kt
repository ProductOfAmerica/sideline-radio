package app.sideline.radio.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.HERO_LOGO
import app.sideline.radio.ui.components.LogoDisc
import app.sideline.radio.ui.components.PAIR_SEPARATOR
import app.sideline.radio.ui.components.PlacedWhile
import app.sideline.radio.ui.components.SQUARE_CORNER
import app.sideline.radio.ui.components.ShowLogo
import app.sideline.radio.ui.theme.Sideline

/** A disc's corners, as a share of its side: a circle. */
private const val DISC_CORNER = 0.5f

/**
 * The hero's art in flight, over the card, which would clip it: composed ahead with the page, placed only between the
 * card's ends, and drawn only where [flight] pairs a mini player's piece with it. [art] is the hero's.
 */
@Composable
internal fun Flyers(flight: PlayerFlight, motion: PlayerMotion, art: PlayingArt) {
    PlacedWhile({ motion.flying }) {
        when (art) {
            // Home first, so the away disc lies over it.
            is PlayingArt.Teams -> {
                Flyer(flight, motion, ArtSlot.Home) { LogoDisc(art.home, HERO_DISC, image = HERO_LOGO) }
                Flyer(flight, motion, ArtSlot.Away) { AwayDisc(flight, motion, art.away) }
            }

            is PlayingArt.Team -> Flyer(flight, motion, ArtSlot.Single) { side -> ShowLogo(art.logo, side, image = side, corner = { lerp(start = DISC_CORNER, stop = SQUARE_CORNER, fraction = motion.progress) }) }

            is PlayingArt.Crest -> Flyer(flight, motion, ArtSlot.Single) { side -> ShowLogo(art.url, side, image = side) }

            is PlayingArt.Cover -> Flyer(flight, motion, ArtSlot.Single) { side -> Cover(flight, motion, art.url, side) }
        }
    }
}

/**
 * The flyer for the hero's [slot]: [content] composed at the hero's size, and moved from the mini player's piece to the
 * hero's as it draws, which is after both are placed, in the frame the flight begins too.
 */
@Composable
private fun Flyer(flight: PlayerFlight, motion: PlayerMotion, slot: ArtSlot, content: @Composable (side: Dp) -> Unit) {
    val pixels = flight.piece(ArtEnd.Hero, slot).value?.size?.width ?: return
    if (pixels == 0) return
    val side = with(LocalDensity.current) { pixels.toDp() }
    DisposableEffect(flight, slot) {
        flight.ready(slot, composed = true)
        onDispose { flight.ready(slot, composed = false) }
    }
    Box(
        Modifier
            .requiredSize(side)
            .drawWithContent {
                val path = flight.path(slot) ?: return@drawWithContent
                // The mini player's row at rest is in from the side, at its top.
                val from = path.from.translate(translateX = motion.miniLeft, translateY = motion.miniTop)
                val at = lerp(start = from, stop = path.to, fraction = motion.progress)
                translate(left = at.center.x - size.width / 2, top = at.center.y - size.height / 2) {
                    scale(at.width / size.width) { this@drawWithContent.drawContent() }
                }
            }
            // The content is recorded once, and the canvas moves it.
            .graphicsLayer(),
    ) { content(side) }
}

/** The away team's disc, in the ring it has on the mini player, thinning to none as the discs part. */
@Composable
private fun AwayDisc(flight: PlayerFlight, motion: PlayerMotion, url: String?) {
    val separator = Sideline.colors.separator
    val ring = Modifier.drawBehind {
        val scale = flight.scale(ArtSlot.Away, motion.progress) ?: return@drawBehind
        drawCircle(separator, radius = size.minDimension / 2 + PAIR_SEPARATOR.toPx() * (1 - motion.progress) / scale)
    }
    LogoDisc(url, HERO_DISC, ring, image = HERO_LOGO)
}

/** An episode's cover, its corners rounding and its shadow coming in as it grows. */
@Composable
private fun Cover(flight: PlayerFlight, motion: PlayerMotion, url: String?, side: Dp) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = motion.progress
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .dropShadow(CoverShape, CoverShadow),
    )
    Box(
        Modifier.graphicsLayer {
            clip = true
            // In the flyer's own pixels, which the canvas scales.
            val scale = flight.scale(ArtSlot.Single, motion.progress) ?: 1f
            shape = RoundedCornerShape(lerp(ART_CORNER, COVER_CORNER, motion.progress).toPx() / scale)
        },
    ) { Artwork(url = url, size = side, corner = 0.dp) }
}
