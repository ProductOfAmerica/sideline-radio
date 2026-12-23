package app.sideline.radio.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.Clock
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.Playable
import app.sideline.radio.ui.components.CrewOption
import app.sideline.radio.ui.components.FlashSurface
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.LocalSheetWash
import app.sideline.radio.ui.components.LockupMiddle
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.controlsBeside
import app.sideline.radio.ui.components.isShort
import app.sideline.radio.ui.components.isWide
import app.sideline.radio.ui.components.lockupMiddle
import app.sideline.radio.ui.components.matchupWash
import app.sideline.radio.ui.components.rememberNow
import app.sideline.radio.ui.components.rememberScoreFlash
import app.sideline.radio.ui.components.schoolWash
import app.sideline.radio.ui.components.shownScore
import app.sideline.radio.ui.theme.Sideline
import kotlin.time.Duration

/** How much of what lies under the controls shows before a scroll, at most: kit.js's player() peek. */
private val PEEK = 188.dp

/** What is kept clear under the controls when nothing lies under them: kit.js's player() with no peek. */
private val NO_PEEK = 48.dp

/** Kept over and under a hero, more with larger text: a score's "Final" and a cover's shadow reach past it, where the scroll would cut them. */
private val HERO_CLEAR = 12.dp

private const val WASH_TRANSITION_MS = 220

/** From this a tall window sets the hero and the controls beside each other, as a short, wide one does. */
private val BESIDE_FROM = 840.dp

/** The widest the hero and the controls stand beside each other in a tall window. */
private val BESIDE_WIDEST = 1080.dp

/** The widest the player's one column is in a wide window. */
private val COLUMN_WIDEST = 560.dp

/**
 * The Now Playing page for [player]: a top bar with the status, the hero centered in the room the crew switch, the title,
 * the timeline and the transport leave under it (in a short, wide window, or a very wide one, the hero and those controls
 * sit side by side, see [Stage] and [playerShape]), and what lies below (other crews, the game's or the show's details) peeking in at the bottom. A game washes
 * its top with its two teams' colors, the away side's from [schoolColors] (by school id) where no crew of its school
 * gives it; anything else with its school's. [page] is what is known about it: its record, or until that has come what
 * named it ([orPicked]). It scrolls by [scroll]; [handles] are what the card attaches to it.
 */
@Composable
internal fun PlayerScreen(
    player: NowPlaying,
    page: PlayerPageState,
    scroll: ScrollState,
    handles: PageHandles,
    schoolColors: Map<Int, ArgbColor>,
    clock: Clock,
    position: Duration,
    choices: PlaybackChoices,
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
    val teams by rememberUpdatedState((target as? Wash.Edges)?.teams)
    val row = (shown?.details as? PlayerDetails.Broadcast)?.row
    val flash by rememberUpdatedState(rememberScoreFlash(row?.shownScore(), FlashSurface.Screen))
    val sheetWash = LocalSheetWash.current
    if (sheetWash != null) {
        // The card reads the wash as it draws, so its band follows each frame of a fade without a copy. Handed up in this
        // effect's body, which runs before the page's first frame.
        DisposableEffect(sheetWash) {
            sheetWash.value = { flash.over(Wash.Edges(left = left, right = right, teams = teams)) }
            onDispose { sheetWash.value = null }
        }
    }

    val crewOptions = if (row != null && shown.crewOrder.isNotEmpty()) rememberCrewOptions(row, shown.crewOrder, clock) else emptyList()
    val chooseCrew: (String) -> Unit = { id ->
        if (row != null && id != player.id) crewPlayable(row, id, clock.now())?.let(onPlayCrew)
    }

    // A replay known only from the listening history is headed by its teams too, and its record will put details under them.
    val headedByTeams = row?.away != null || (shown == null && heroArt(player, shown) is PlayingArt.Teams)

    val shape = playerShape(LocalWindowInfo.current.containerDpSize)
    CompositionLocalProvider(LocalMutedInk provides if (target is Wash.Edges) colors.mutedOnWash else colors.secondary) {
        Column(Modifier.fillMaxSize()) {
            TopBar(player, onClose, onDrive, handles.close)
            // Ends above the navigation bar: the scroll clips to its own bounds, so nothing scrolls under the bar's buttons.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(bottom = LocalBottomChrome.current)) {
                Stage(
                    viewport = maxHeight,
                    modifier = Modifier.fillMaxWidth().verticalScroll(scroll),
                    expectsBelow = headedByTeams && shown == null && page != PlayerPageState.Failed,
                    shape = shape,
                    hero = { room -> Hero(player, shown, room, clock, starred, onStar, handles.art) },
                    controls = {
                        PlayerControls(
                            player = player,
                            shown = shown,
                            headedByTeams = headedByTeams,
                            crews = crewOptions,
                            onChooseCrew = chooseCrew,
                            position = position,
                            choices = choices,
                            starred = starred,
                            onStar = onStar,
                            onStop = onStop,
                            onPlayPause = onPlayPause,
                            onRetry = onRetry,
                            onSeekBack = onSeekBack,
                            onSeekForward = onSeekForward,
                            onSeek = onSeek,
                            onGoToLive = onGoToLive,
                        )
                    },
                    below = { Below(crewOptions, player, chooseCrew, onPlayPause, shown?.details, onLink, onShow, onRetryShow) },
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
 * What the card attaches to the page: [art] to each piece of the hero's art, which flies between the card's ends, and
 * [close] to the chevron, which takes focus as the card opens.
 */
internal data class PageHandles(val art: (slot: ArtSlot, url: String?) -> Modifier, val close: Modifier)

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

/** How the player's page is laid out: the hero and the controls [sideBySide] or one over the other, no wider than [widest]. */
internal data class PlayerShape(val sideBySide: Boolean, val widest: Dp)

/**
 * The player's layout in [window]: side by side in a short, wide window, and in a tall one wide enough for it, else one
 * column, kept to a width in a wide window.
 */
internal fun playerShape(window: DpSize): PlayerShape = when {
    !isWide(window) -> PlayerShape(sideBySide = false, widest = Dp.Infinity)
    isShort(window) -> PlayerShape(sideBySide = true, widest = Dp.Infinity)
    window.width >= BESIDE_FROM -> PlayerShape(sideBySide = true, widest = BESIDE_WIDEST)
    else -> PlayerShape(sideBySide = false, widest = COLUMN_WIDEST)
}

/** The parts [Stage] lays out. */
private enum class StagePart { Hero, Controls, Below }

/**
 * The page under the top bar, [viewport] tall before it scrolls: [hero] centered in the room [controls] leave above
 * them, and [below] under them, up to [PEEK] of it showing, or [NO_PEEK] kept clear when it is empty and nothing is
 * expected there; [expectsBelow] while details are on their way, so they do not move the hero as they come. [hero] is told
 * its room. On a screen too short for the hero and the controls, the page grows and scrolls rather than squeezing them.
 * [shape] says whether they stand beside each other, so the main disc needs no scroll: in halves of the width, but the
 * controls never narrower than [TRANSPORT_MIN_WIDTH]. All of it keeps to [shape]'s width, in the middle.
 */
@Composable
private fun Stage(
    viewport: Dp,
    modifier: Modifier,
    expectsBelow: Boolean,
    shape: PlayerShape,
    hero: @Composable (room: DpSize) -> Unit,
    controls: @Composable () -> Unit,
    below: @Composable () -> Unit,
) {
    SubcomposeLayout(modifier) { constraints ->
        val sideBySide = shape.sideBySide
        val width = minOf(constraints.maxWidth, shape.widest.roundToPx())
        val margin = (constraints.maxWidth - width) / 2
        val free = Constraints(maxWidth = width)
        val widths = stageWidths(width, sideBySide)
        // A screen reader reads each column through, rather than across the two line by line.
        val group = if (sideBySide) Modifier.semantics { isTraversalGroup = true } else Modifier
        val belowParts = subcompose(StagePart.Below, below).map { part -> part.measure(free) }
        val controlParts = subcompose(StagePart.Controls) { Box(group) { controls() } }.map { part -> part.measure(Constraints(maxWidth = widths.controls)) }
        val belowHeight = belowParts.sumOf { part -> part.height }
        val controlsHeight = controlParts.sumOf { part -> part.height }
        val under = when {
            belowHeight > 0 -> minOf(PEEK.roundToPx(), belowHeight)
            expectsBelow -> PEEK.roundToPx()
            else -> NO_PEEK.roundToPx()
        }
        // Beside the controls the hero has the whole viewport's height to size its art to.
        val room = if (sideBySide) viewport.roundToPx() else (viewport.roundToPx() - controlsHeight - under).coerceAtLeast(0)
        val heroParts = subcompose(StagePart.Hero) { Box(group) { hero(DpSize(width = widths.hero.toDp(), height = room.toDp())) } }.map { part -> part.measure(Constraints(maxWidth = widths.hero)) }
        val heroHeight = heroParts.fold(0) { tallest, part -> maxOf(tallest, part.height) }
        val clearHero = heroHeight + (HERO_CLEAR * fontScale).roundToPx() * 2
        val places = if (sideBySide) {
            val stage = maxOf(viewport.roundToPx() - under, controlsHeight, clearHero)
            StagePlaces(hero = stage, controls = IntOffset(x = widths.hero, y = (stage - controlsHeight) / 2), below = stage)
        } else {
            val stage = maxOf(room, clearHero)
            StagePlaces(hero = stage, controls = IntOffset(x = 0, y = stage), below = stage + controlsHeight)
        }
        val height = places.below + maxOf(belowHeight, under)
        layout(width = constraints.maxWidth, height = maxOf(height, constraints.minHeight)) {
            heroParts.forEach { part -> part.place(x = margin + (widths.hero - part.width) / 2, y = (places.hero - part.height) / 2) }
            stack(controlParts, places.controls + IntOffset(x = margin, y = 0))
            stack(belowParts, IntOffset(x = margin, y = places.below))
        }
    }
}

/** How wide [Stage]'s hero and controls are, in pixels. */
private data class StageWidths(val hero: Int, val controls: Int)

/** Both [width] wide, one over the other; [sideBySide], they share it ([controlsBeside]). */
private fun Density.stageWidths(width: Int, sideBySide: Boolean): StageWidths {
    if (!sideBySide) return StageWidths(hero = width, controls = width)
    val controls = controlsBeside(space = width, least = TRANSPORT_MIN_WIDTH.roundToPx())
    return StageWidths(hero = width - controls, controls = controls)
}

/** Where [Stage] puts its parts, in pixels: the height the [hero] is centered in, and where [controls] and what is [below] start. */
private data class StagePlaces(val hero: Int, val controls: IntOffset, val below: Int)

/** Places [parts] one under another from [from]. */
private fun Placeable.PlacementScope.stack(parts: List<Placeable>, from: IntOffset) {
    var top = from.y
    parts.forEach { part ->
        part.place(x = from.x, y = top)
        top += part.height
    }
}

/** [rememberNow] for [row]'s crews: read again when the first closed one opens, so the switch offers it without a reopen. */
@Composable
private fun rememberCrewOptions(row: Matchup, order: List<String>, clock: Clock): List<CrewOption> {
    val now = rememberNow(row, clock) { at -> nextOpening(row, at) }
    return crewOptions(row, order, now, clock.zone())
}
