package app.sideline.radio.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.LogoDisc
import app.sideline.radio.ui.components.LogoPair
import app.sideline.radio.ui.components.ShowLogo

// kit.js's mini() art: a game's logos at 30 dp, other art at 34.
private val PAIR_LOGO = 30.dp
private val ART = 34.dp
private val ART_CORNER = 7.dp

/** [artwork] at the mini player's sizes. */
@Composable
internal fun MiniArt(artwork: PlayingArt) {
    when (artwork) {
        is PlayingArt.Teams -> LogoPair(home = artwork.home, away = artwork.away, size = PAIR_LOGO)
        is PlayingArt.Team -> LogoDisc(artwork.logo, ART)
        is PlayingArt.Crest -> ShowLogo(artwork.url, ART)
        is PlayingArt.Cover -> Artwork(url = artwork.url, size = ART, corner = ART_CORNER)
    }
}
