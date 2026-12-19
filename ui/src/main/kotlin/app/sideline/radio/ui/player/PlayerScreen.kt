package app.sideline.radio.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.Clock
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.Playable
import app.sideline.radio.ui.components.ArtworkHeroCard
import app.sideline.radio.ui.components.CrewOption
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.LocalSheetWash
import app.sideline.radio.ui.components.MatchupHeroCard
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.rememberNow
import app.sideline.radio.ui.components.schoolWash
import app.sideline.radio.ui.components.wash
import app.sideline.radio.ui.components.withFeedScore
import app.sideline.radio.ui.game.Details
import app.sideline.radio.ui.game.hasShownDetails
import app.sideline.radio.ui.theme.Sideline
import kotlin.time.Duration

private val HORIZONTAL_PAD = 18.dp
private val TOP_PAD = 6.dp
private val BOTTOM_PAD = 18.dp
private val PEEK_STRIP_HEIGHT = 54.dp
private val CONTROLS_BUDGET = 216.dp
private val CONTROLS_BUDGET_WITH_UTILITY = 274.dp
private val HERO_VERTICAL_CUSHION = 20.dp
private val MIN_HERO_SIZE = 168.dp
private val HERO_MIN_HEIGHT = 224.dp
private const val WASH_TRANSITION_MS = 220

/**
 * The Now Playing page for [player]: the playing game or episode as a hero card, its crews, title, seek bar and
 * transport, with the game's or the show's details peeking below. Its top takes a wash of the playing team's colour.
 * [page] is what has loaded about the item.
 */
@Composable
fun PlayerScreen(
    player: NowPlaying,
    page: PlayerPageState,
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
    val target = player.item?.color?.let(::schoolWash)
    // The wash's strong edge, which the hero's card is also tinted with, and its faint one.
    val wash by animateColorAsState(target?.left ?: field, tween(WASH_TRANSITION_MS), label = "playerWash")
    val farWash by animateColorAsState(target?.right ?: field, tween(WASH_TRANSITION_MS), label = "playerFarWash")
    val sheetWash = LocalSheetWash.current
    if (sheetWash != null) {
        // The sheet reads the wash as it draws, as standaloneWash does, so its band follows each frame of a fade without
        // a copy. Handed up in this effect's body, which runs before the sheet's first frame.
        DisposableEffect(sheetWash) {
            sheetWash.value = { Wash.Edges(left = wash, right = farWash) }
            onDispose { sheetWash.value = null }
        }
    }

    val shown = page.shownFor(player.id)
    val broadcastRow = (shown?.details as? PlayerDetails.Broadcast)?.row
    val crewOptions = if (broadcastRow != null && shown.crewOrder.isNotEmpty()) {
        rememberCrewOptions(broadcastRow, shown.crewOrder, clock)
    } else {
        emptyList()
    }
    val chooseCrew: (String) -> Unit = { id ->
        if (broadcastRow != null && id != player.id) {
            crewPlayable(broadcastRow, id, clock.now())?.let(onPlayCrew)
        }
    }

    // The wash behind a player page shown on its own, where no sheet draws it. It is read where it is drawn, so its
    // animation redraws without composing this again. Remembered as the compiler remembers a lambda written inline: a
    // new one each composition would redraw the page.
    val standaloneWash = remember(field) { Modifier.wash { Wash.Edges(left = wash, right = farWash) } }
    CompositionLocalProvider(LocalMutedInk provides if (target != null) colors.mutedOnWash else colors.secondary) {
        Column(Modifier.fillMaxSize().then(if (sheetWash == null) standaloneWash else Modifier)) {
            TopBar(player, onClose, onDrive)
            PlayerStage(
                player = player,
                shown = shown,
                clock = clock,
                crewOptions = crewOptions,
                onChooseCrew = chooseCrew,
                wash = { wash },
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
                onLink = onLink,
                onShow = onShow,
                onRetryShow = onRetryShow,
            )
        }
    }
}

/** The scrolling stage under the top bar: the first fold, then the crews and details cards that peek below it. */
@Composable
private fun ColumnScope.PlayerStage(
    player: NowPlaying,
    shown: PlayerPageState.Loaded?,
    clock: Clock,
    crewOptions: List<CrewOption>,
    onChooseCrew: (String) -> Unit,
    wash: () -> Color,
    position: Duration,
    starred: Set<String>,
    onStar: (School) -> Unit,
    onStop: () -> Unit,
    onPlayPause: () -> Unit,
    onRetry: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onSeek: (Duration) -> Unit,
    onGoToLive: () -> Unit,
    onLink: (String) -> Unit,
    onShow: (String) -> Unit,
    onRetryShow: () -> Unit,
) {
    val crews = stageCrews(crewOptions)
    val hasBelowFold = crews.overflow.isNotEmpty() || shown.hasDetailsCard()
    val bottomChrome = LocalBottomChrome.current

    val action = player.mainAction()
    val loadedShow = ((shown?.details as? PlayerDetails.Episode)?.show?.show as? Load.Loaded)?.value
    val offer = when {
        player.isBehindLive() && action != MainAction.Retry -> UtilityOffer.JumpToLive
        loadedShow != null -> UtilityOffer.ShowLink(loadedShow)
        else -> null
    }

    // Ends above the navigation bar: the scroll clips to its own bounds, so the stage never scrolls under the bar's buttons.
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(bottom = bottomChrome)) {
        val budget = stageBudget(maxWidth = maxWidth, maxHeight = maxHeight, hasBelowFold = hasBelowFold, hasUtilityRow = offer != null)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = HORIZONTAL_PAD,
                    end = HORIZONTAL_PAD,
                    top = TOP_PAD,
                    bottom = BOTTOM_PAD,
                ),
        ) {
            FirstFold(player, shown, budget, wash(), clock, embeddedCrews = crews.embedded, onChooseCrew = onChooseCrew) {
                PlayerControls(
                    player = player,
                    shown = shown,
                    action = action,
                    offer = offer,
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
            }

            BelowFold(
                overflowCrews = crews.overflow,
                selected = player.id,
                onChooseCrew = onChooseCrew,
                shown = shown,
                onLink = onLink,
                onShow = onShow,
                onRetryShow = onRetryShow,
            )
        }
    }
}

/** What the stage shows first, over at least [StageBudget.firstFoldMinHeight]: the hero, and [controls] at the bottom. */
@Composable
private fun FirstFold(
    player: NowPlaying,
    shown: PlayerPageState.Loaded?,
    budget: StageBudget,
    wash: Color,
    clock: Clock,
    embeddedCrews: List<CrewOption>,
    onChooseCrew: (String) -> Unit,
    controls: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = budget.firstFoldMinHeight),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Upper stage: Hero centered vertically in its responsive budget.
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = budget.heroBudget),
            contentAlignment = Alignment.Center,
        ) {
            PlayerHero(player, shown, wash, budget, clock, embeddedCrews = embeddedCrews, onChooseCrew = onChooseCrew)
        }

        // Lower stage: Metadata + Timeline + 5-Icon Transport + Utility Sub-Row anchored cleanly near the bottom.
        controls()
    }
}

/** What peeks below the first fold: the crews the hero has no room for, then the game's or the show's card. */
@Composable
private fun BelowFold(
    overflowCrews: List<CrewOption>,
    selected: String?,
    onChooseCrew: (String) -> Unit,
    shown: PlayerPageState.Loaded?,
    onLink: (String) -> Unit,
    onShow: (String) -> Unit,
    onRetryShow: () -> Unit,
) {
    // Overflow crew selector, for 3+ crews or any "Starts at..." unavailable crew.
    if (overflowCrews.isNotEmpty()) {
        OverflowCrewCard(
            options = overflowCrews,
            selected = selected,
            onChoose = onChooseCrew,
        )
    }

    // Peeking bottom details card ("Game details" or "About the show").
    BottomCard(shown, onLink = onLink, onShow = onShow, onRetryShow = onRetryShow)
}

/** The matchup card for a game of two teams, its score's time in the zone [clock] gives, else the artwork. */
@Composable
private fun PlayerHero(player: NowPlaying, shown: PlayerPageState.Loaded?, wash: Color, budget: StageBudget, clock: Clock, embeddedCrews: List<CrewOption>, onChooseCrew: (String) -> Unit) {
    val broadcastRow = (shown?.details as? PlayerDetails.Broadcast)?.row?.withFeedScore()
    val away = broadcastRow?.away
    if (broadcastRow != null && away != null) {
        MatchupHeroCard(
            row = broadcastRow,
            away = away,
            badge = player.heroBadge(broadcastRow),
            wash = wash,
            minHeight = budget.matchupMinHeight,
            embeddedCrews = embeddedCrews,
            selectedCrew = player.id,
            onChooseCrew = onChooseCrew,
            zone = clock.zone(),
        )
    } else {
        ArtworkHeroCard(
            artworkUrl = player.item?.artworkUrl,
            isLive = player.isLive,
            fullBleed = shown?.details is PlayerDetails.Episode,
            heroSize = budget.artworkSize,
        )
    }
}

@Composable
private fun BottomCard(shown: PlayerPageState.Loaded?, onLink: (String) -> Unit, onShow: (String) -> Unit, onRetryShow: () -> Unit) {
    when (val details = shown?.details) {
        is PlayerDetails.Broadcast -> details.row.game?.let { game ->
            Details(
                game = game,
                onLink = onLink,
                modifier = Modifier.padding(top = 14.dp),
                withEvent = true,
                heading = "Game details",
            )
        }

        is PlayerDetails.Episode -> details.show?.let { lookup ->
            ShowCard(
                show = lookup.show,
                onShow = onShow,
                onRetry = onRetryShow,
            )
        }

        null -> Unit
    }
}

private fun PlayerPageState.Loaded?.hasDetailsCard(): Boolean = when (val details = this?.details) {
    is PlayerDetails.Broadcast -> details.row.game?.hasShownDetails(withEvent = true) == true
    is PlayerDetails.Episode -> details.show != null && details.show.show !is Load.Loading
    null -> false
}

/** Where the stage shows the crews: in the hero ([embedded]) when it has room for them, else in a card below ([overflow]). */
private data class StageCrews(val embedded: List<CrewOption>, val overflow: List<CrewOption>)

/** How the stage's height is shared between the hero and the controls. */
private data class StageBudget(val firstFoldMinHeight: Dp, val heroBudget: Dp, val artworkSize: Dp, val matchupMinHeight: Dp)

private fun stageCrews(options: List<CrewOption>): StageCrews = if (embedCrewsInHero(options)) StageCrews(embedded = options, overflow = emptyList()) else StageCrews(embedded = emptyList(), overflow = options)

/** The budget of a stage [maxHeight] tall, which ends above the navigation bar. */
private fun stageBudget(maxWidth: Dp, maxHeight: Dp, hasBelowFold: Boolean, hasUtilityRow: Boolean): StageBudget {
    val contentWidth = (maxWidth - HORIZONTAL_PAD * 2).coerceAtLeast(160.dp)
    // Fill the full viewport height when there is no bottom card; when a card exists below,
    // reserve a Spotify-style peek strip at the bottom so its header peeks into view.
    val firstFoldMinHeight = if (hasBelowFold) {
        (maxHeight - TOP_PAD - PEEK_STRIP_HEIGHT).coerceAtLeast(0.dp)
    } else {
        // 1.dp guard avoids sub-pixel rounding turning on a 1px scroll range when no card is below.
        (maxHeight - TOP_PAD - BOTTOM_PAD - 1.dp).coerceAtLeast(0.dp)
    }
    val controlsBudget = if (hasUtilityRow) CONTROLS_BUDGET_WITH_UTILITY else CONTROLS_BUDGET
    val heroBudget = (firstFoldMinHeight - controlsBudget).coerceAtLeast(MIN_HERO_SIZE)
    return StageBudget(
        firstFoldMinHeight = firstFoldMinHeight,
        heroBudget = heroBudget,
        artworkSize = minOf(contentWidth, (heroBudget - HERO_VERTICAL_CUSHION).coerceAtLeast(MIN_HERO_SIZE)),
        matchupMinHeight = minOf(contentWidth, (heroBudget - HERO_VERTICAL_CUSHION).coerceAtLeast(HERO_MIN_HEIGHT)),
    )
}

/**
 * Re-evaluates [crewOptions] when the earliest closed crew window opens so the switch unlocks live
 * without closing and reopening the player sheet.
 */
@Composable
private fun rememberCrewOptions(row: Matchup, order: List<String>, clock: Clock): List<CrewOption> {
    val now = rememberNow(row, clock) { at -> nextOpening(row, at) }
    return crewOptions(row, order, now, clock.zone())
}
