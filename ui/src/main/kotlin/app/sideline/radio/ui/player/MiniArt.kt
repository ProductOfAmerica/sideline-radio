package app.sideline.radio.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.LogoDisc
import app.sideline.radio.ui.components.LogoPair
import app.sideline.radio.ui.components.ShowLogo

// kit.js's mini() art: a game's logos at 30 dp, other art at 34.
private val PAIR_LOGO = 30.dp
private val ART = 34.dp
private val ART_CORNER = 7.dp

/** What the mini player shows at its left: kit.js's mini() art. */
internal sealed interface MiniArtwork {
    /** A game's two teams, each logo on a white disc, the away team's over the home team's. */
    data class Teams(val home: String?, val away: String?) : MiniArtwork

    /** One team's logo on a white disc: a replay with no opponent. */
    data class Team(val logo: String?) : MiniArtwork

    /** A live show's school crest on its white square. */
    data class Crest(val url: String?) : MiniArtwork

    /** An episode's own artwork, or the cover of an item nothing more is known of. */
    data class Cover(val url: String?) : MiniArtwork
}

/**
 * What the mini player shows for [player]: [game]'s teams; a replay's teams, from what the listening history keeps of
 * it, as one resumed from Continue listening has no game; a live show's crest; else its own cover. A team's logo is
 * always on a white disc, as a dark logo vanishes on the bar's school colors.
 */
internal fun miniArtwork(player: NowPlaying, game: MiniGame?): MiniArtwork {
    val url = player.item?.artworkUrl
    val replay = player.item?.description as? ListenedItem.Replay
    return when {
        game != null -> MiniArtwork.Teams(home = game.homeLogo, away = game.awayLogo)
        replay != null -> replay.away?.let { away -> MiniArtwork.Teams(home = replay.home.logoUrl, away = away.logoUrl) } ?: MiniArtwork.Team(replay.home.logoUrl ?: url)
        player.isLive -> MiniArtwork.Crest(url)
        else -> MiniArtwork.Cover(url)
    }
}

/** [artwork] at the mini player's sizes. */
@Composable
internal fun MiniArt(artwork: MiniArtwork) {
    when (artwork) {
        is MiniArtwork.Teams -> LogoPair(home = artwork.home, away = artwork.away, size = PAIR_LOGO)
        is MiniArtwork.Team -> LogoDisc(artwork.logo, ART)
        is MiniArtwork.Crest -> ShowLogo(artwork.url, ART)
        is MiniArtwork.Cover -> Artwork(url = artwork.url, size = ART, corner = ART_CORNER)
    }
}
