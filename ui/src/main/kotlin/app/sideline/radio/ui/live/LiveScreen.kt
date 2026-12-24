package app.sideline.radio.ui.live

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.Clock
import app.sideline.radio.data.Chip
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.playableAt
import app.sideline.radio.lists.LatestEpisode
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.lists.LiveDay
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.CardIndication
import app.sideline.radio.ui.components.Feed
import app.sideline.radio.ui.components.FlashSurface
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalBottomChrome
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.LocalSchoolColors
import app.sideline.radio.ui.components.MatchupLockup
import app.sideline.radio.ui.components.PlayerIds
import app.sideline.radio.ui.components.PreloadImages
import app.sideline.radio.ui.components.PrimaryPill
import app.sideline.radio.ui.components.PublishStatusStrip
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.ROW_LOGO
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.RowTap
import app.sideline.radio.ui.components.ScrollToTopWhenAsked
import app.sideline.radio.ui.components.SegmentedControl
import app.sideline.radio.ui.components.Wash
import app.sideline.radio.ui.components.besideItem
import app.sideline.radio.ui.components.endsAboveChrome
import app.sideline.radio.ui.components.hapticClick
import app.sideline.radio.ui.components.headerItem
import app.sideline.radio.ui.components.isPlaying
import app.sideline.radio.ui.components.keptFocus
import app.sideline.radio.ui.components.listenHaptic
import app.sideline.radio.ui.components.lockupMiddle
import app.sideline.radio.ui.components.matchupWash
import app.sideline.radio.ui.components.refreshAction
import app.sideline.radio.ui.components.rememberFeed
import app.sideline.radio.ui.components.rememberScoreFlash
import app.sideline.radio.ui.components.rowTap
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.components.shownScore
import app.sideline.radio.ui.components.tapHaptic
import app.sideline.radio.ui.components.wash
import app.sideline.radio.ui.components.wideWindow
import app.sideline.radio.ui.settings.SettingsButton
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.flow.Flow

/** The widest the hero's lockup is drawn in a wide window. */
private val HERO_WIDEST = 560.dp

/** How far past the hero's lockup a tap on it is taken and shaded, out of the room around it. */
private val HERO_TAP_ROOM = 12.dp

/**
 * Live's two lists. On Today, the listener's first game on air, else their next today ([Today.hero]), heads the
 * list on a wash of its teams' colors, and takes a tap as its row in a list would. [player] says what the player has:
 * the taps, the rows' rings and the hero's pill depend on it. At each of [asked], Live's tab tapped again, the list
 * scrolls to its top.
 */
@Composable
fun LiveScreen(
    state: LiveState,
    asked: Flow<Unit>,
    player: PlayerIds,
    onDay: (LiveDay) -> Unit,
    onChip: (Chip?) -> Unit,
    rows: RowActions,
    onListen: (Matchup) -> Unit,
    onPause: () -> Unit,
    onEdit: () -> Unit,
    onPlayEpisode: (LatestEpisode) -> Unit,
    onRetry: () -> Unit,
    onRetryEpisodes: () -> Unit,
    onRefresh: suspend () -> Unit,
    onSettings: () -> Unit,
) {
    // Past the first screen, the rest of today's logos load quietly so a scroll finds them ready.
    (state.today as? Load.Loaded)?.value?.let { PreloadImages(it.logos, ROW_LOGO, ROW_LOGO) }
    val colors = Sideline.colors
    // Today's list while Today is chosen: its hero heads it.
    val todayShown = when (state.day) {
        LiveDay.Today -> (state.today as? Load.Loaded)?.value
        LiveDay.Upcoming -> null
    }
    val hero = todayShown?.hero
    val schoolColors = LocalSchoolColors.current
    val heroWash = remember(hero, schoolColors) { hero?.let { matchupWash(it, schoolColors) } ?: Wash.None }
    val washed = heroWash != Wash.None
    val flash = rememberScoreFlash(hero?.shownScore(), FlashSurface.Screen)
    // Remembered as the compiler remembers a lambda written inline: a new one each composition would redraw the list.
    val readWash = remember(heroWash, flash) { { flash.over(heroWash) } }
    val wash = remember(readWash) { Modifier.wash(wash = readWash) }
    if (washed) PublishStatusStrip(readWash)

    CompositionLocalProvider(LocalMutedInk provides if (washed) colors.mutedOnWash else colors.secondary) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // From the top of the screen, as its page paints the same behind the status bar.
            Spacer(Modifier.fillMaxSize().then(wash))
            val viewport = maxHeight - WindowInsets.statusBars.asPaddingValues().calculateTopPadding() - LocalBottomChrome.current
            val wide = wideWindow()
            val shape = heroShape()
            val teamDisc = shape.teamDisc(viewport, LocalDensity.current.fontScale)
            val padding = screenPadding()
            val feed = rememberFeed(padding)
            ScrollToTopWhenAsked(asked, feed)
            KeepPlaceAsRowsMove(feed, state)
            val days: @Composable (Modifier) -> Unit = { modifier -> SegmentedControl(LiveDay.entries, state.day, ::dayName, onDay, modifier) }
            PullToRefresh(onRefresh, Modifier.fillMaxSize()) {
                Feed(feed, Modifier.fillMaxSize().endsAboveChrome(), padding) {
                    headerItem("Live", wide, action = { SettingsButton(onSettings) }, beside = days)
                    besideItem(key = "days", contentType = "segment", wide = wide, beside = days, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
                    if (todayShown != null && hero != null) {
                        item(key = "hero", contentType = "hero") {
                            Hero(hero, todayShown.today, shape, teamDisc, player, rows, onListen, onPause)
                        }
                    }
                    when (state.day) {
                        LiveDay.Today -> today(state.today, state.scoresCannotConnect, player, rows, TodayActions(onChip, onEdit, onPlayEpisode, onRetry, onRetryEpisodes))
                        LiveDay.Upcoming -> upcoming(state.upcoming, player, rows, onChip, onRetry)
                    }
                }
            }
        }
    }
}

/**
 * [row] as Live's hero, laid out as [shape] says, its start written from [today], its teams in discs of [teamDisc]. A tap
 * on them does what one on a row does, by [actions]. Under them a white pill: Pause while [player] can pause it, else
 * Listen, which [onListen] plays, opening the player too when it is loaded. isPlaying matches an id against the row and
 * its crews, as a row's tap does.
 */
@Composable
private fun Hero(row: Matchup, today: ListenerDay, shape: HeroShape, teamDisc: Dp, player: PlayerIds, actions: RowActions, onListen: (Matchup) -> Unit, onPause: () -> Unit) {
    val away = checkNotNull(row.away) { "Live's hero is a game" }
    val middle = remember(row, today) { lockupMiddle(row, today) }
    val pill: @Composable (Modifier) -> Unit = { modifier ->
        if (row.streamUrl != null) HeroPill(row, playing = row.isPlaying(player.pausable), loaded = row.isPlaying(player.loaded), actions.clock, onListen, onPause, modifier)
    }
    val tap = rowTap(row, player.loaded, actions.clock.now())
    val lockup: @Composable (Modifier, String?) -> Unit = { modifier, context ->
        MatchupLockup(row.home, away, middle, teamDisc, modifier.heroTap(tap) { tap?.let { chosen -> actions.onTap(row, chosen) } }.padding(HERO_TAP_ROOM), context = context)
    }
    when (shape) {
        HeroShape.Line -> HeroLine(lockup, pill)
        HeroShape.Full -> HeroColumn(row, Modifier, lockup, pill)
        HeroShape.Centred -> HeroColumn(row, Modifier.wrapContentWidth().widthIn(max = HERO_WIDEST), lockup, pill)
    }
}

/** Does [onTap] at a tap on the hero's lockup, felt and said to a screen reader as [tap]. */
@Composable
private fun Modifier.heroTap(tap: RowTap?, onTap: () -> Unit): Modifier = refreshAction().keptFocus().clickable(interactionSource = null, indication = CardIndication, onClickLabel = tap?.label, onClick = hapticClick({ tapHaptic(tap) }, onTap))

/** A short, wide window's hero: the teams and score on one line, with no line under them, and the [pill] at its end. */
@Composable
private fun HeroLine(lockup: @Composable (Modifier, String?) -> Unit, pill: @Composable (Modifier) -> Unit) {
    Row(
        // Room for "On air", which rises above the discs.
        Modifier.fillMaxWidth().padding(start = 20.dp - HERO_TAP_ROOM, end = 20.dp, top = 16.dp - HERO_TAP_ROOM, bottom = 12.dp - HERO_TAP_ROOM),
        horizontalArrangement = Arrangement.spacedBy(26.dp - HERO_TAP_ROOM),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { lockup(Modifier.widthIn(max = HERO_WIDEST + HERO_TAP_ROOM * 2), null) }
        pill(Modifier)
    }
}

/** kit.css's .hero.lead, as wide as [width] leaves it: the teams and score, [row]'s line under them, and the [pill]. */
@Composable
private fun HeroColumn(row: Matchup, width: Modifier, lockup: @Composable (Modifier, String?) -> Unit, pill: @Composable (Modifier) -> Unit) {
    val context = remember(row) { heroContext(row) }
    Column(Modifier.fillMaxWidth().then(width).padding(start = 20.dp - HERO_TAP_ROOM, end = 20.dp - HERO_TAP_ROOM, top = 30.dp - HERO_TAP_ROOM, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        lockup(Modifier, context)
        pill(Modifier.padding(top = 16.dp - HERO_TAP_ROOM))
    }
}

/** The hero's white pill: Pause while it [playing], else Listen. One [loaded] can play whatever its status says. */
@Composable
private fun HeroPill(row: Matchup, playing: Boolean, loaded: Boolean, clock: Clock, onListen: (Matchup) -> Unit, onPause: () -> Unit, pill: Modifier) {
    val haptic = { listenHaptic(playing, playable = loaded || row.playableAt(clock.now()) != null) }
    if (playing) {
        PrimaryPill("Pause", hapticClick(haptic, onPause), pill, icon = Icons.Pause)
    } else {
        PrimaryPill("Listen", hapticClick(haptic) { onListen(row) }, pill, icon = Icons.Play, clickLabel = RowTap.Play.label)
    }
}

/** The line under the hero's teams: its sport, its tournament and whose call it is, as kit.js writes it. */
private fun heroContext(row: Matchup): String = listOfNotNull(row.genderedSport?.label, row.game?.tournament, row.crew).joinToString(" · ")

private fun dayName(day: LiveDay): String = when (day) {
    LiveDay.Today -> "Today"
    LiveDay.Upcoming -> "Upcoming"
}
