package app.sideline.radio.ui.player

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.Matchup

/** The art of what plays, as the mini player and Drive mode's now playing draw it, each at its own sizes: kit.js's mini() art. */
internal sealed interface PlayingArt {
    /** A game's two teams, each logo on a white disc, the away team's over the home team's. */
    data class Teams(val home: String?, val away: String?) : PlayingArt

    /** One team's logo on a white disc: a replay with no opponent. */
    data class Team(val logo: String?) : PlayingArt

    /** A live show's school crest on its white square. */
    data class Crest(val url: String?) : PlayingArt

    /** An episode's own artwork, or the cover of an item nothing more is known of. */
    data class Cover(val url: String?) : PlayingArt
}

/**
 * The art of [player]: [teams], the playing game's when the caller knows them; a replay's teams, from what the listening
 * history keeps of it, as one resumed from Continue listening has no game; a live show's crest; else its own cover. A
 * team's logo is always on a white disc, as a dark logo vanishes on a school's colors.
 */
internal fun playingArt(player: NowPlaying, teams: PlayingArt.Teams?): PlayingArt {
    val url = player.item?.artworkUrl
    val replay = player.item?.description as? ListenedItem.Replay
    return when {
        teams != null -> teams
        replay != null -> replay.away?.let { away -> PlayingArt.Teams(home = replay.home.logoUrl, away = away.logoUrl) } ?: PlayingArt.Team(replay.home.logoUrl ?: url)
        player.isLive -> PlayingArt.Crest(url)
        else -> PlayingArt.Cover(url)
    }
}

/** [row]'s two teams, for [playingArt]; null for a show with no opponent. */
internal fun teamsOf(row: Matchup): PlayingArt.Teams? = row.away?.let { away -> PlayingArt.Teams(home = row.home.logoUrl, away = away.logoUrl) }

/** The mini player's game's two teams, for [playingArt]. */
internal fun teamsOf(game: MiniGame): PlayingArt.Teams = PlayingArt.Teams(home = game.homeLogo, away = game.awayLogo)
