package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import app.sideline.radio.ui.theme.Sideline
import coil3.compose.AsyncImage

/** kit.css's .art, .artlogo and .artnone: a square with corners a fifth of its side. */
private const val ART_CORNER = 0.2f

/** kit.css's .artnone: its headphones at 46 percent of the square. */
private const val NO_ART_ICON = 0.46f

/**
 * The artwork that heads what has no teams to show (a podcast episode, a show with no opponent, a test stream), a square
 * of [heroSize] on the wash with no card of its own. Cover art ([fullBleed]) fills the square, cropped; a school's crest
 * sits on a white square, kit.css's .artlogo ([ShowLogo]). With no artwork, or until it loads, kit.css's .artnone: a
 * ringed square with headphones, or a radio while [isLive].
 */
@Composable
internal fun ArtworkHeroCard(
    artworkUrl: String?,
    isLive: Boolean,
    fullBleed: Boolean,
    heroSize: Dp,
) {
    when {
        artworkUrl == null -> NoArtwork(heroSize, isLive)
        fullBleed -> CoverArt(artworkUrl, heroSize, isLive)
        else -> ShowLogo(artworkUrl, heroSize)
    }
}

/** [url] cropped to the square of [size], over [NoArtwork] until it has drawn. */
@Composable
private fun CoverArt(url: String, size: Dp, isLive: Boolean) {
    val shape = RoundedCornerShape(size * ART_CORNER)
    var drawn by remember(url) { mutableStateOf(false) }
    Box(Modifier.size(size).clip(shape)) {
        if (!drawn) NoArtwork(size, isLive)
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onSuccess = { drawn = true },
            onError = { drawn = false },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** kit.css's .artnone: a ringed square of [size] with headphones, or a radio for a live broadcast ([isLive]). */
@Composable
private fun NoArtwork(size: Dp, isLive: Boolean) {
    val colors = Sideline.colors
    Box(Modifier.size(size).outline(corner = size * ART_CORNER), contentAlignment = Alignment.Center) {
        Icon(if (isLive) Icons.Radio else Icons.Headphones, colors.secondary, Modifier.size(size * NO_ART_ICON))
    }
}
