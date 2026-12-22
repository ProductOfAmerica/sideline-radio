package app.sideline.radio.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.LogoDisc
import app.sideline.radio.ui.components.LogoPair
import app.sideline.radio.ui.components.ShowLogo

internal val ART_CORNER = 7.dp

// kit.js's mini() art: a game's logos at 30 dp, other art at 34.
private val PAIR_LOGO = 30.dp
private val ART = 34.dp

/** [artwork] at the mini player's sizes; [art] gives each piece its modifier, by its slot and image. */
@Composable
internal fun MiniArt(artwork: PlayingArt, art: (slot: ArtSlot, url: String?) -> Modifier) {
    when (artwork) {
        is PlayingArt.Teams -> LogoPair(
            home = artwork.home,
            away = artwork.away,
            size = PAIR_LOGO,
            homeModifier = art(ArtSlot.Home, artwork.home),
            awayModifier = art(ArtSlot.Away, artwork.away),
        )

        is PlayingArt.Team -> LogoDisc(artwork.logo, ART, art(ArtSlot.Single, artwork.logo))

        is PlayingArt.Crest -> ShowLogo(artwork.url, ART, art(ArtSlot.Single, artwork.url))

        is PlayingArt.Cover -> Box(art(ArtSlot.Single, artwork.url)) { Artwork(url = artwork.url, size = ART, corner = ART_CORNER) }
    }
}
