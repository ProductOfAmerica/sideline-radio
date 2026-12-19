package app.sideline.radio.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.Clock
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.data.Side
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.Playable
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.CrewOption
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.LocalSheetWash
import app.sideline.radio.ui.components.LockupMiddle
import app.sideline.radio.ui.components.MatchupLockup
import app.sideline.radio.ui.components.ShowLogo
import app.sideline.radio.ui.components.StarButton
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.lockupMiddle
import app.sideline.radio.ui.components.matchupWash
import app.sideline.radio.ui.components.outline
import app.sideline.radio.ui.components.rememberNow
import app.sideline.radio.ui.components.schoolWash
import app.sideline.radio.ui.components.wash
import app.sideline.radio.ui.game.Details
import app.sideline.radio.ui.theme.Sideline
import kotlin.time.Duration

/** The team discs of the player's hero: kit.js's player frames draw them at 100. */
private val HERO_DISC = 100.dp

/** kit.css's .hero: its sides. */
private val HERO_SIDES = 20.dp

/** How much of what lies under the controls shows before a scroll, at most: kit.js's player() peek. */
private val PEEK = 188.dp

/** What is kept clear under the controls when nothing lies under them: kit.js's player() with no peek. */
private val NO_PEEK = 48.dp

// kit.css's .cover: the mockup's 276 on its 400 dp phone at most, smaller to fit the room the controls leave.
private val COVER_MAX = 276.dp
private val COVER_MIN = 120.dp
private val COVER_MARGIN = 24.dp
private val COVER_CORNER = 18.dp
private val CoverShape = RoundedCornerShape(COVER_CORNER)

/** kit.css's .cover shadow: 0 22px 48px rgba(0, 0, 0, .5). */
private val CoverShadow = Shadow(radius = 48.dp, color = Color.Black, offset = DpOffset(x = 0.dp, y = 22.dp), alpha = 0.5f)

// kit.css's .coverless: a ring with the radio, for what has no artwork.
private val COVERLESS = 120.dp
private val COVERLESS_ICON = 52.dp

private const val WASH_TRANSITION_MS = 220

/**
 * The Now Playing page for [player]: a top bar with the status, the hero centered in the room the crew switch, the title,
 * the timeline and the transport leave under it, and what lies below (other crews, the game's or the show's details)
 * peeking in at the bottom. A game washes its top with its two teams' colors, the away side's from [schoolColors] (by
 * school id) where no crew of its school gives it; anything else with its school's. [page] is what has loaded about it.
 */
@Composable
fun PlayerScreen(
    player: NowPlaying,
    page: PlayerPageState,
    schoolColors: Map<Int, ArgbColor>,
    clock: Clock,
    position: Duration,
    starred: Set<String>,
    onStar: (School) -> Unit,
    onClose: () -> Unit,
    onDrive: () -> Unit,
    onStop: () -> Unit,
    onPlayPause: () -> Unit,
    onRetry: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onSeek: (Duration) -> Unit,
    onGoToLive: () -> Unit,
    onPlayCrew: (Playable) -> Unit,
    onLink: (String) -> Unit,
    onShow: (String) -> Unit,
    onRetryShow: () -> Unit,
) {
    val colors = Sideline.colors
    val field = colors.field
    val shown = page.shownFor(player.id)
    val target = playerWash(player, shown, schoolColors)
    // Each edge fades to its next color as another item, or its record, comes.
    val left by animateColorAsState((target as? Wash.Edges)?.left ?: field, tween(WASH_TRANSITION_MS), label = "playerWashLeft")
    val right by animateColorAsState((target as? Wash.Edges)?.right ?: field, tween(WASH_TRANSITION_MS), label = "playerWashRight")
    val sheetWash = LocalSheetWash.current
    if (sheetWash != null) {
        // The sheet reads the wash as it draws, as standaloneWash does, so its band follows each frame of a fade without
        // a copy. Handed up in this effect's body, which runs before the sheet's first frame.
        DisposableEffect(sheetWash) {
            sheetWash.value = { Wash.Edges(left = left, right = right) }
            onDispose { sheetWash.value = null }
        }
    }

    val row = (shown?.details as? PlayerDetails.Broadcast)?.row
    val crewOptions = if (row != null && shown.crewOrder.isNotEmpty()) rememberCrewOptions(row, shown.crewOrder, clock) else emptyList()
    val chooseCrew: (String) -> Unit = { id ->
        if (row != null && id != player.id) crewPlayable(row, id, clock.now())?.let(onPlayCrew)
    }

    // The wash behind a player page shown on its own, where no sheet draws it. It is read where it is drawn, so its
    // animation redraws without composing this again. Remembered as the compiler remembers a lambda written inline: a
    // new one each composition would redraw the page.
    val standaloneWash = remember(field) { Modifier.wash { Wash.Edges(left = left, right = right) } }
    CompositionLocalProvider(LocalMutedInk provides if (target is Wash.Edges) colors.mutedOnWash else colors.secondary) {
        Column(Modifier.fillMaxSize().then(if (sheetWash == null) standaloneWash else Modifier)) {
            TopBar(player, onClose, onDrive)
            // Ends above the navigation bar: the scroll clips to its own bounds, so nothing scrolls under the bar's buttons.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(bottom = LocalBottomChrome.current)) {
                Stage(
                    viewport = maxHeight,
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    hero = { room -> Hero(player, shown, room, clock, starred, onStar) },
                    controls = {
                        PlayerControls(
                            player = player,
                            shown = shown,
                            crews = crewOptions,
                            onChooseCrew = chooseCrew,
                            position = position,
                            starred = starred,
                            onStar = onStar,
                            onStop = onStop,
                            onPlayPause = onPlayPause,
                            onRetry = onRetry,
                            onSeekBack = onSeekBack,
                            onSeekForward = onSeekForward,
                            onSeek = onSeek,
                            onGoToLive = onGoToLive,
                            onShow = onShow,
                        )
                    },
                    below = { Below(crewOptions, player.id, chooseCrew, shown, onLink, onShow, onRetryShow) },
                )
            }
        }
    }
}

/**
 * The page's wash: a game's split between its teams' colors (the away side's from [schoolColors] where no crew of its
 * school gives it), else the color of the school [player] plays; none for an item with no color.
 */
internal fun playerWash(player: NowPlaying, shown: PlayerPageState.Loaded?, schoolColors: Map<Int, ArgbColor>): Wash {
    val row = (shown?.details as? PlayerDetails.Broadcast)?.row
    return if (row?.away != null) matchupWash(row, schoolColors) else player.item?.color?.let(::schoolWash) ?: Wash.None
}

/**
 * [row]'s lockup middle on the player, its days and times written from [today], without what the top bar already
 * says: "On air" over a game on air, and "Pregame" under one about to start.
 */
internal fun playerMiddle(row: Matchup, today: ListenerDay): LockupMiddle {
    val middle = lockupMiddle(row, today)
    return when (row.status) {
        is BroadcastStatus.OnAir -> middle.copy(over = null)
        is BroadcastStatus.Pregame -> middle.copy(under = null)
        is BroadcastStatus.StartsAt, is BroadcastStatus.UntimedNotOpen, is BroadcastStatus.UntimedOpen, is BroadcastStatus.Final, is BroadcastStatus.Replay -> middle
    }
}

/** The line under the hero's teams: the sport and the tournament. The crew switch names the crews. */
internal fun heroContext(row: Matchup): String? = listOfNotNull(row.genderedSport?.label, row.game?.tournament).takeIf { it.isNotEmpty() }?.joinToString(" · ")

/** The parts [Stage] lays out. */
private enum class StagePart { Hero, Controls, Below }

/**
 * The page under the top bar, [viewport] tall before it scrolls: [hero] centered in the room [controls] leave above
 * them, and [below] under them, up to [PEEK] of it showing, or [NO_PEEK] kept clear when it is empty. [hero] is told
 * its room. On a screen too short for the hero and the controls, the page grows and scrolls rather than squeezing them.
 */
@Composable
private fun Stage(
    viewport: Dp,
    modifier: Modifier,
    hero: @Composable (room: DpSize) -> Unit,
    controls: @Composable () -> Unit,
    below: @Composable () -> Unit,
) {
    SubcomposeLayout(modifier) { constraints ->
        val width = constraints.maxWidth
        val free = Constraints(maxWidth = width)
        val belowParts = subcompose(StagePart.Below, below).map { it.measure(free) }
        val controlParts = subcompose(StagePart.Controls, controls).map { it.measure(free) }
        val belowHeight = belowParts.sumOf { it.height }
        val controlsHeight = controlParts.sumOf { it.height }
        val under = if (belowHeight == 0) NO_PEEK.roundToPx() else minOf(PEEK.roundToPx(), belowHeight)
        val room = (viewport.roundToPx() - controlsHeight - under).coerceAtLeast(0)
        val heroParts = subcompose(StagePart.Hero) { hero(DpSize(width.toDp(), room.toDp())) }.map { it.measure(free) }
        val stage = heroParts.fold(room) { tallest, part -> maxOf(tallest, part.height) }
        val height = stage + controlsHeight + maxOf(belowHeight, under)
        layout(width, maxOf(height, constraints.minHeight)) {
            heroParts.forEach { part -> part.place((width - part.width) / 2, (stage - part.height) / 2) }
            var top = stage
            (controlParts + belowParts).forEach { part ->
                part.place(0, top)
                top += part.height
            }
        }
    }
}

/** What heads the page: a game's two teams, each with its star, else the artwork, sized to its [room]. */
@Composable
private fun Hero(player: NowPlaying, shown: PlayerPageState.Loaded?, room: DpSize, clock: Clock, starred: Set<String>, onStar: (School) -> Unit) {
    val row = (shown?.details as? PlayerDetails.Broadcast)?.row
    val away = row?.away
    if (row != null && away != null) {
        GameHero(row, away, clock, starred, onStar)
    } else {
        ArtworkHero(player.item?.artworkUrl, isLive = player.isLive, cover = shown?.details is PlayerDetails.Episode, side = coverSide(room))
    }
}

/** [row]'s teams, a star beside each whose school one of its broadcasts names, its days and times in the zone [clock] gives. */
@Composable
private fun GameHero(row: Matchup, away: Side, clock: Clock, starred: Set<String>, onStar: (School) -> Unit) {
    val middle = remember(row, clock) { playerMiddle(row, ListenerDay(clock.now(), clock.zone())) }
    MatchupLockup(
        home = row.home,
        away = away,
        middle = middle,
        disc = HERO_DISC,
        modifier = Modifier.padding(horizontal = HERO_SIDES),
        context = heroContext(row),
        homeTrailing = starBeside(schoolOf(row, row.home), starred, onStar),
        awayTrailing = starBeside(schoolOf(row, away), starred, onStar),
    )
}

/** The star beside a team's name, for its [school]; none for a side whose school is not known. */
private fun starBeside(school: School?, starred: Set<String>, onStar: (School) -> Unit): (@Composable () -> Unit)? = school?.let { known ->
    { StarButton(starred = known.id in starred, name = known.name, onClick = { onStar(known) }) }
}

/**
 * The artwork that heads what has no teams to show, with no card behind it: an episode's [cover] of [side], cropped and
 * shadowed; a show's school crest on its white square; a ring with the radio (or headphones, for what is not live) when
 * there is none.
 */
@Composable
private fun ArtworkHero(url: String?, isLive: Boolean, cover: Boolean, side: Dp) {
    when {
        url == null -> Box(Modifier.size(COVERLESS).outline(), contentAlignment = Alignment.Center) {
            Icon(if (isLive) Icons.Radio else Icons.Headphones, LocalMutedInk.current, Modifier.size(COVERLESS_ICON))
        }

        cover -> Box(Modifier.dropShadow(CoverShape, CoverShadow)) { Artwork(url, side, COVER_CORNER) }

        else -> ShowLogo(url, side)
    }
}

/** The artwork's side in [room]: the mockup's at most, smaller to keep [COVER_MARGIN] clear around it, never under [COVER_MIN]. */
private fun coverSide(room: DpSize): Dp = minOf(COVER_MAX, room.width - COVER_MARGIN * 2, room.height - COVER_MARGIN * 2).coerceAtLeast(COVER_MIN)

/**
 * What lies under the controls: the crews when there are more than the switch holds, then the game's details or the
 * episode's show. Nothing while none of them has anything to show.
 */
@Composable
private fun Below(
    crews: List<CrewOption>,
    selected: String?,
    onChooseCrew: (String) -> Unit,
    shown: PlayerPageState.Loaded?,
    onLink: (String) -> Unit,
    onShow: (String) -> Unit,
    onRetryShow: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (crews.isNotEmpty() && !crewsInSwitch(crews)) OverflowCrewCard(crews, selected, onChooseCrew)
        when (val details = shown?.details) {
            is PlayerDetails.Broadcast -> details.row.game?.let { game -> Details(game = game, onLink = onLink, modifier = Modifier.padding(top = 14.dp), heading = "Game details") }

            is PlayerDetails.Episode -> details.show?.let { lookup -> ShowCard(show = lookup.show, onShow = onShow, onRetry = onRetryShow) }

            null -> Unit
        }
    }
}

/** [rememberNow] for [row]'s crews: read again when the first closed one opens, so the switch offers it without a reopen. */
@Composable
private fun rememberCrewOptions(row: Matchup, order: List<String>, clock: Clock): List<CrewOption> {
    val now = rememberNow(row, clock) { at -> nextOpening(row, at) }
    return crewOptions(row, order, now, clock.zone())
}
