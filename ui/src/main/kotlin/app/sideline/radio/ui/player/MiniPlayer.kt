package app.sideline.radio.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.NowPlaying.Status
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.schoolColors
import app.sideline.radio.playback.PlayerConnection
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.CornerIndication
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.LogoPair
import app.sideline.radio.ui.components.RoundIndication
import app.sideline.radio.ui.components.ShowLogo
import app.sideline.radio.ui.components.outline
import app.sideline.radio.ui.components.washTone
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.datetime.TimeZone

// kit.css's .mini: 58 dp tall with 10 dp corners, a faint white ring inside its edge, and a shadow cast upward only,
// 0 -8px 24px -6px rgba(0, 0, 0, .55), so it lifts off what scrolls under it but not off the bottom bar.
private val HEIGHT = 58.dp
private val CORNER = 10.dp
private val BarShape = RoundedCornerShape(CORNER)
private val BarIndication = CornerIndication(CORNER)
private val BarShadow = Shadow(radius = 24.dp, color = Color.Black, spread = (-6).dp, offset = DpOffset(x = 0.dp, y = (-8).dp), alpha = 0.55f)
private val RING = Color(0x17FFFFFF)

// kit.css's .mini parts: a game's logos at 30 dp, other art at 34, and the play or pause control's 44 dp target.
private val PAIR_LOGO = 30.dp
private val ART = 34.dp
private val ART_CORNER = 7.dp
private val CONTROL = 44.dp
private val CONTROL_ICON = 22.dp

/** kit.css's .mini .sub .g: the on-air green lightened to read on a school's color. */
private val ON_AIR_ON_GROUND = Color(0xFF7DF0A6)

/** kit.css's .mini .sub: the ink at 78 percent. */
private const val SECONDARY_ALPHA = 0.78f

// kit.js's solid(): a school's wash tone at half strength, lifted 12 of 255 off black.
private const val SOLID_SHARE = 0.5f
private const val SOLID_LIFT = 12f / 255f

/** Text on the bar, the on-air green's included, is at least this contrast against its lighter end. */
private const val MIN_CONTRAST = 4.5f

/** What a contrast ratio adds to each luminance for viewing flare: https://www.w3.org/TR/WCAG21/#dfn-contrast-ratio */
private const val VIEWING_FLARE = 0.05f

private const val COLOR_TRANSITION_MS = 220

/**
 * The bar above the tabs while something is loaded. It reads what is playing itself, from [core], so
 * the shell around it does not recompose whenever playback changes. Its button acts through [connection]. A score's
 * time is written in the zone [clock] gives.
 */
@Composable
fun MiniPlayer(core: Core, clock: Clock, connection: PlayerConnection, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val player by core.collectPlaying()
    when (player.status) {
        Status.Idle -> Unit

        Status.Loading, Status.Playing, Status.Pregame, Status.Postgame, Status.Paused, Status.Ended, Status.Failed, Status.NotOnAir, Status.NoLongerOnAir -> {
            val game by core.collectPlayingGame()
            MiniPlayerBar(player, game, clock, onOpen, onMainAction = { connection.perform(player) }, modifier)
        }
    }
}

/** The playing game's two teams as the mini player draws them, home first: their logos, and their colors when known. */
internal data class MiniGame(val homeLogo: String?, val awayLogo: String?, val homeColor: ArgbColor?, val awayColor: ArgbColor?)

/**
 * The game this state plays, from the facts its play intent handed on ([CoreState.picked]): the away side's color is a
 * crew's of its school, else the school list's the catalog holds. Null for an episode or a show, and for an item no
 * play intent of this process put there.
 */
internal fun CoreState.playingGame(): MiniGame? {
    val facts = picked?.takeIf { it.item.id == playing.item?.id }?.facts ?: return null
    val away = facts.away ?: return null
    val crewColor = facts.crews.firstOrNull { crew -> crew.school?.name == away.name }?.school?.color
    return MiniGame(homeLogo = facts.home.logoUrl, awayLogo = away.logoUrl, homeColor = facts.school?.color, awayColor = crewColor ?: listedColor(away.schoolId))
}

/** The mini player's ground, from its [start] at the left to its [end], and the inks that read on it. */
internal data class MiniPlayerPalette(val start: Color, val end: Color, val ink: Color, val secondary: Color, val onAir: Color)

/**
 * The bar's palette for a game of [home]'s and [away]'s colors: a ground made of the two, or of the one known twice (a
 * show's or an episode's school), or the inner grey with neither. White ink, but the dark where a bright school's
 * ground would leave white below [MIN_CONTRAST]; the light on-air green where it reads, else the ink.
 */
internal fun miniPlayerPalette(home: ArgbColor?, away: ArgbColor?): MiniPlayerPalette {
    val colors = Sideline.colors
    val start = miniGround(home ?: away)
    val end = miniGround(away ?: home)
    val lighter = if (start.luminance() >= end.luminance()) start else end
    val ink = if (contrastRatio(first = colors.ink, second = lighter) >= MIN_CONTRAST) colors.ink else colors.onButton
    val onAir = if (contrastRatio(first = ON_AIR_ON_GROUND, second = lighter) >= MIN_CONTRAST) ON_AIR_ON_GROUND else ink
    return MiniPlayerPalette(start = start, end = end, ink = ink, secondary = ink.copy(alpha = SECONDARY_ALPHA), onAir = onAir)
}

/** kit.js's solid(): [color]'s wash tone ([washTone]) at half strength, lifted off black; the inner grey for none. */
internal fun miniGround(color: ArgbColor?): Color {
    if (color == null) return Sideline.colors.inner
    val tone = washTone(color)
    return Color(red = tone.red * SOLID_SHARE + SOLID_LIFT, green = tone.green * SOLID_SHARE + SOLID_LIFT, blue = tone.blue * SOLID_SHARE + SOLID_LIFT)
}

/** The WCAG contrast ratio of two colors, from 1 to 21. */
internal fun contrastRatio(first: Color, second: Color): Float {
    val firstLuminance = first.luminance()
    val secondLuminance = second.luminance()
    return (maxOf(firstLuminance, secondLuminance) + VIEWING_FLARE) / (minOf(firstLuminance, secondLuminance) + VIEWING_FLARE)
}

/** [playingGame] of what is playing, while the caller's lifecycle is started, each change once. */
@Composable
private fun Core.collectPlayingGame(): State<MiniGame?> = remember(this) { state.map(CoreState::playingGame).distinctUntilChanged() }.collectAsStateWithLifecycle(initialValue = state.value.playingGame())

/** The color the catalog's school list gives the school [schoolId], while it holds the list. */
private fun CoreState.listedColor(schoolId: Int?): ArgbColor? {
    val schools = (catalog.schools.load as? Load.Loaded)?.value
    return if (schoolId == null || schools == null) null else schoolColors(schools)[schoolId]
}

/** kit.css's .mini: the playing item's art, its title over its status, and its play or pause control, on the game's colors. */
@Composable
private fun MiniPlayerBar(player: NowPlaying, game: MiniGame?, clock: Clock, onOpen: () -> Unit, onMainAction: () -> Unit, modifier: Modifier) {
    val palette = miniPlayerPalette(home = game?.homeColor ?: player.item?.color, away = game?.awayColor)
    val start by animateColorAsState(palette.start, tween(COLOR_TRANSITION_MS), label = "miniPlayerStart")
    val end by animateColorAsState(palette.end, tween(COLOR_TRANSITION_MS), label = "miniPlayerEnd")
    val ink by animateColorAsState(palette.ink, tween(COLOR_TRANSITION_MS), label = "miniPlayerInk")
    val secondary by animateColorAsState(palette.secondary, tween(COLOR_TRANSITION_MS), label = "miniPlayerSecondary")
    val onAir by animateColorAsState(palette.onAir, tween(COLOR_TRANSITION_MS), label = "miniPlayerOnAir")

    Row(
        modifier
            .fillMaxWidth()
            .height(HEIGHT)
            .dropShadow(BarShape, BarShadow)
            .clip(BarShape)
            // kit.css's 100 degrees is all but level on a bar this low.
            .drawBehind { drawRect(Brush.horizontalGradient(listOf(start, end))) }
            .outline(RING, corner = CORNER)
            .clickable(interactionSource = null, indication = BarIndication, onClick = onOpen)
            .padding(start = 12.dp, end = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiniArt(player, game)
        Column(Modifier.weight(1f)) {
            BasicText(player.scoredTitle().orEmpty(), style = Sideline.type.rowTitle.copy(color = ink, fontSize = 13.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            miniLine(player, clock.zone(), onAir)?.let { line ->
                BasicText(line, style = Sideline.type.rowLine.copy(color = secondary), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        }
        val action = player.mainAction()
        Box(
            Modifier
                .size(CONTROL)
                .clickable(interactionSource = null, indication = RoundIndication, role = Role.Button, onClick = onMainAction),
            contentAlignment = Alignment.Center,
        ) {
            Icon(action.icon, ink, Modifier.size(CONTROL_ICON), contentDescription = action.label)
        }
    }
}

/** A game's two logos, else a live show's crest on its white square, else an episode's or a replay's cover. */
@Composable
private fun MiniArt(player: NowPlaying, game: MiniGame?) {
    val url = player.item?.artworkUrl
    when {
        game != null -> LogoPair(home = game.homeLogo, away = game.awayLogo, size = PAIR_LOGO)
        player.isLive -> ShowLogo(url, ART)
        else -> Artwork(url = url, size = ART, corner = ART_CORNER)
    }
}

/** The line under the title: the status with the game's clock, its status word in [onAir] green while on air, else the item's own line. */
private fun miniLine(player: NowPlaying, zone: TimeZone, onAir: Color): AnnotatedString? {
    val line = player.scoredStatusLine(zone) ?: return player.item?.subtitle?.let(::AnnotatedString)
    val status = player.statusLine()
    if (status == null || !player.isOnAir()) return AnnotatedString(line)
    return buildAnnotatedString {
        withStyle(SpanStyle(color = onAir, fontWeight = FontWeight.Medium)) { append(status) }
        append(line.removePrefix(status))
    }
}
