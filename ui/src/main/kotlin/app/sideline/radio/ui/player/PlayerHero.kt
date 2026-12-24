package app.sideline.radio.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.Clock
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.data.Side
import app.sideline.radio.data.schoolOf
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.LockupCenter
import app.sideline.radio.ui.components.LockupMiddle
import app.sideline.radio.ui.components.LockupSize
import app.sideline.radio.ui.components.MatchupLockup
import app.sideline.radio.ui.components.ShowLogo
import app.sideline.radio.ui.components.TeamStar
import app.sideline.radio.ui.components.outline

/** The team discs of the player's hero: kit.js's player frames draw them at 100. */
internal val HERO_DISC = 100.dp

internal val COVER_CORNER = 18.dp
internal val CoverShape = RoundedCornerShape(COVER_CORNER)

/** kit.css's .cover shadow: 0 22px 48px rgba(0, 0, 0, .5). */
internal val CoverShadow = Shadow(radius = 48.dp, color = Color.Black, offset = DpOffset(x = 0.dp, y = 22.dp), alpha = 0.5f)

/** kit.css's .hero: its sides. */
private val HERO_SIDES = 20.dp

// kit.css's .cover: the mockup's 276 on its 400 dp phone at most, smaller to fit the room the controls leave.
private val COVER_MAX = 276.dp
private val COVER_MIN = 120.dp
private val COVER_MARGIN = 24.dp

// kit.css's .coverless: a ring with the radio, for what has no artwork.
private val COVERLESS = 120.dp
private val COVERLESS_ICON = 52.dp

/**
 * The art that heads [player]'s page: the teams of the game [shown] holds, else what the mini player draws with no game
 * ([playingArt]), so the two ends of the card show one thing.
 */
internal fun heroArt(player: NowPlaying, shown: PlayerPageState.Loaded?): PlayingArt = playingArt(player, (shown?.details as? PlayerDetails.Broadcast)?.row?.let(::teamsOf))

/**
 * What heads the page: a game's two teams, each with its star, else the art ([heroArt]), sized to its [room]. [art] gives
 * each piece of art its modifier.
 */
@Composable
internal fun Hero(
    player: NowPlaying,
    shown: PlayerPageState.Loaded?,
    room: DpSize,
    clock: Clock,
    starred: Set<String>,
    onStar: (School) -> Unit,
    art: (slot: ArtSlot, url: String?) -> Modifier,
) {
    val row = (shown?.details as? PlayerDetails.Broadcast)?.row
    val away = row?.away
    if (row != null && away != null) {
        GameHero(row, away, clock, starred, onStar, art)
        return
    }
    val side = coverSide(room)
    when (val heading = heroArt(player, shown)) {
        // Teams with no game shown are a replay's, from the listening history.
        is PlayingArt.Teams -> HistoryHero(checkNotNull(player.item?.description as? ListenedItem.Replay) { "Only a replay's history names two teams with no game" }, art)

        is PlayingArt.Team -> LogoHero(heading.logo, player.isLive, side, art(ArtSlot.Single, heading.logo))

        is PlayingArt.Crest -> LogoHero(heading.url, player.isLive, side, art(ArtSlot.Single, heading.url))

        is PlayingArt.Cover -> CoverHero(heading.url, player.isLive, side, art(ArtSlot.Single, heading.url))
    }
}

/** A replay's two teams as the listening history names them, laid out as its record will be, with no score yet. */
@Composable
private fun HistoryHero(replay: ListenedItem.Replay, art: (slot: ArtSlot, url: String?) -> Modifier) {
    val away = checkNotNull(replay.away) { "A replay of a game has two teams" }
    MatchupLockup(
        home = Side(name = replay.home.name, logoUrl = replay.home.logoUrl, score = null),
        away = Side(name = away.name, logoUrl = away.logoUrl, score = null),
        middle = LockupMiddle(over = null, center = LockupCenter.Unknown, under = null),
        disc = HERO_DISC,
        modifier = Modifier.padding(horizontal = HERO_SIDES),
        context = replay.sport,
        size = LockupSize.Player,
        homeDisc = art(ArtSlot.Home, replay.home.logoUrl),
        awayDisc = art(ArtSlot.Away, away.logoUrl),
    )
}

/** [row]'s teams, a star beside each whose school one of its broadcasts names, its days and times in the zone [clock] gives. */
@Composable
private fun GameHero(row: Matchup, away: Side, clock: Clock, starred: Set<String>, onStar: (School) -> Unit, art: (slot: ArtSlot, url: String?) -> Modifier) {
    val middle = remember(row, clock) { playerMiddle(row, ListenerDay(clock.now(), clock.zone())) }
    MatchupLockup(
        home = row.home,
        away = away,
        middle = middle,
        disc = HERO_DISC,
        modifier = Modifier.padding(horizontal = HERO_SIDES),
        context = heroContext(row),
        homeTrailing = starBeside(row.schoolOf(row.home), starred, onStar),
        awayTrailing = starBeside(row.schoolOf(away), starred, onStar),
        size = LockupSize.Player,
        homeDisc = art(ArtSlot.Home, row.home.logoUrl),
        awayDisc = art(ArtSlot.Away, away.logoUrl),
    )
}

/** The star beside a team's name, for its [school]; none for a side whose school is not known. */
private fun starBeside(school: School?, starred: Set<String>, onStar: (School) -> Unit): (@Composable () -> Unit)? = school?.let { known ->
    { TeamStar(starred = known.id in starred, name = known.name, onClick = { onStar(known) }) }
}

// What heads a page with no teams to show, with no card behind it.

/** A show's school crest or one team's logo on its white square, or the ring with none. */
@Composable
private fun LogoHero(url: String?, isLive: Boolean, side: Dp, art: Modifier) {
    if (url == null) Coverless(isLive) else ShowLogo(url, side, art, image = side)
}

/** An episode's cover of [side], cropped and shadowed, or the ring with none. */
@Composable
private fun CoverHero(url: String?, isLive: Boolean, side: Dp, art: Modifier) {
    if (url == null) Coverless(isLive) else Box(art.dropShadow(CoverShape, CoverShadow)) { Artwork(url = url, size = side, corner = COVER_CORNER) }
}

/** A ring with the radio, or headphones for what is not live, for what has no artwork. */
@Composable
private fun Coverless(isLive: Boolean) {
    Box(Modifier.size(COVERLESS).outline(), contentAlignment = Alignment.Center) {
        Icon(if (isLive) Icons.Radio else Icons.Headphones, LocalMutedInk.current, Modifier.size(COVERLESS_ICON))
    }
}

/** The artwork's side in [room]: the mockup's at most, smaller to keep [COVER_MARGIN] clear around it, never under [COVER_MIN]. */
private fun coverSide(room: DpSize): Dp = minOf(COVER_MAX, room.width - COVER_MARGIN * 2, room.height - COVER_MARGIN * 2).coerceAtLeast(COVER_MIN)
