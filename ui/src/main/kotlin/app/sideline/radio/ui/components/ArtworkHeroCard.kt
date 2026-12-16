package app.sideline.radio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.theme.Sideline
import coil3.compose.AsyncImage

/**
 * Responsive square Spotify artwork hero for podcast episodes, non-game radio shows (`away == null`),
 * test streams, and the brief loading moment before `PlayerDetails` arrives.
 *
 * Podcast cover art ([fullBleed] = true) fills the square edge-to-edge; transparent school crests on
 * coaches/radio shows ([fullBleed] = false) fit cleanly inside with padding so shields are never cropped,
 * and the fallback badge hides as soon as the image loads so it never bleeds behind transparent PNGs.
 */
@Composable
internal fun ArtworkHeroCard(
    artworkUrl: String?,
    isLive: Boolean,
    fullBleed: Boolean,
    heroSize: Dp,
    wash: Color,
) {
    val colors = Sideline.colors
    val cardTop = lerp(colors.panel, wash, 0.48f)
    var imageLoaded by remember(artworkUrl) { mutableStateOf(false) }
    Box(
        Modifier
            .size(heroSize)
            .clip(HERO_SHAPE)
            .background(Brush.verticalGradient(listOf(cardTop, colors.panel)))
            .border(1.dp, colors.hairline, HERO_SHAPE),
        contentAlignment = Alignment.Center,
    ) {
        if (artworkUrl == null || !imageLoaded) ArtworkPlaceholder(isLive)
        if (artworkUrl != null) {
            ArtworkImage(artworkUrl, fullBleed, heroSize, onLoaded = { imageLoaded = it })
        }
    }
}

/** The artwork over its card: edge to edge when [fullBleed], else inset by [LOGO_INSET] of [heroSize]. [onLoaded] says whether it drew. */
@Composable
private fun ArtworkImage(artworkUrl: String, fullBleed: Boolean, heroSize: Dp, onLoaded: (Boolean) -> Unit) {
    AsyncImage(
        model = artworkUrl,
        contentDescription = null,
        contentScale = if (fullBleed) ContentScale.Crop else ContentScale.Fit,
        onSuccess = { onLoaded(true) },
        onError = { onLoaded(false) },
        modifier = if (fullBleed) Modifier.fillMaxSize() else Modifier.fillMaxSize().padding(heroSize * LOGO_INSET),
    )
}

/** The ringed badge an [ArtworkHeroCard] shows until its image has loaded: a radio for a live broadcast, headphones for the rest. */
@Composable
private fun ArtworkPlaceholder(isLive: Boolean) {
    val colors = Sideline.colors
    Box(Modifier.size(76.dp).ringed(colors.inner), contentAlignment = Alignment.Center) {
        Icon(if (isLive) Icons.Radio else Icons.Headphones, colors.secondary, Modifier.size(32.dp))
    }
}
