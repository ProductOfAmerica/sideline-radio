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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import app.sideline.radio.core.Clock
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.Picked
import app.sideline.radio.data.CrewFacts
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.schoolAmong
import app.sideline.radio.ui.components.CornerIndication
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.hapticClick
import app.sideline.radio.ui.components.outline
import app.sideline.radio.ui.components.washTone
import app.sideline.radio.ui.theme.Sideline
import kotlinx.datetime.TimeZone

// kit.css's .mini: 58 dp tall with 10 dp corners, 6 dp in from each side of the bar it sits on, a faint white ring inside
// its edge, and a shadow cast upward only, 0 -8px 24px -6px rgba(0, 0, 0, .55), so it lifts off what scrolls under it
// but not off the bottom bar.
internal val MINI_HEIGHT = 58.dp
internal val MINI_CORNER = 10.dp
internal val MINI_INSET = 6.dp
internal val BarShape = RoundedCornerShape(MINI_CORNER)
internal val BarShadow = Shadow(radius = 24.dp, color = Color.Black, spread = (-6).dp, offset = DpOffset(x = 0.dp, y = (-8).dp), alpha = 0.55f)
private val RING = Color(0x17FFFFFF)

// kit.css's .mini parts: the play or pause control's 44 dp target (the art's are MiniArt.kt's).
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

/** The playing game's two teams as the mini player draws them, home first: their logos, and their colors when known. */
internal data class MiniGame(val homeLogo: String?, val awayLogo: String?, val homeColor: ArgbColor?, val awayColor: ArgbColor?)

/**
 * The game of this pick's facts: the away side's color is a crew's of its school ([schoolAmong]), else its school's in
 * [schoolColors]. Null for facts with no teams: an episode's, a show's, or a pick of the item alone.
 */
internal fun Picked.miniGame(schoolColors: Map<Int, ArgbColor>): MiniGame? {
    val away = facts.away ?: return null
    val crewColor = away.schoolAmong(facts.crews.mapNotNull(CrewFacts::school))?.color
    return MiniGame(homeLogo = facts.home.logoUrl, awayLogo = away.logoUrl, homeColor = facts.school?.color, awayColor = crewColor ?: away.schoolId?.let(schoolColors::get))
}

/** The mini player's ground, from its [start] at the left to its [end], and the inks that read on it. */
internal data class MiniPlayerPalette(val start: Color, val end: Color, val ink: Color, val secondary: Color, val onAir: Color) {
    /** The press shade that goes with [ink]: light where it is white, dark where a bright ground takes the dark ink. */
    val press: Color get() = if (ink == Sideline.colors.ink) Sideline.colors.press else Sideline.colors.pressOnButton
}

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

/** The mini player's colors, each fading to the palette's as that changes. The card's ground draws [start] and [end]. */
@Stable
internal data class MiniColors(val start: State<Color>, val end: State<Color>, val ink: State<Color>, val secondary: State<Color>, val onAir: State<Color>)

@Composable
internal fun rememberMiniColors(palette: MiniPlayerPalette): MiniColors {
    val start = animateColorAsState(palette.start, tween(COLOR_TRANSITION_MS), label = "miniPlayerStart")
    val end = animateColorAsState(palette.end, tween(COLOR_TRANSITION_MS), label = "miniPlayerEnd")
    val ink = animateColorAsState(palette.ink, tween(COLOR_TRANSITION_MS), label = "miniPlayerInk")
    val secondary = animateColorAsState(palette.secondary, tween(COLOR_TRANSITION_MS), label = "miniPlayerSecondary")
    val onAir = animateColorAsState(palette.onAir, tween(COLOR_TRANSITION_MS), label = "miniPlayerOnAir")
    return remember(start, end, ink, secondary, onAir) { MiniColors(start = start, end = end, ink = ink, secondary = secondary, onAir = onAir) }
}

/**
 * kit.css's .mini, the card's lower end: the playing item's art, its title over its status, and its play or pause
 * control. Its ground and its shadow are the card's (PlayerSurface), in its [colors] and [palette]'s press shade.
 * [clock] gives the zone a score's time is written in; [art] gives each piece of art its modifier.
 */
@Composable
internal fun MiniPlayerRow(
    player: NowPlaying,
    game: MiniGame?,
    palette: MiniPlayerPalette,
    colors: MiniColors,
    clock: Clock,
    onOpen: () -> Unit,
    onMainAction: () -> Unit,
    art: (slot: ArtSlot, url: String?) -> Modifier,
    modifier: Modifier = Modifier,
) {
    val ink by colors.ink
    val secondary by colors.secondary
    val onAir by colors.onAir

    Row(
        modifier
            .fillMaxWidth()
            .height(MINI_HEIGHT)
            .outline(RING, corner = MINI_CORNER)
            .clickable(interactionSource = null, indication = CornerIndication(MINI_CORNER, palette.press), onClickLabel = "Open player", onClick = onOpen)
            .padding(start = 12.dp, end = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiniArt(playingArt(player, game?.let(::teamsOf)), art)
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
                .clickable(interactionSource = null, indication = CornerIndication(corner = null, palette.press), role = Role.Button, onClick = hapticClick(action::haptic, onMainAction)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(action.icon, ink, Modifier.size(CONTROL_ICON), contentDescription = controlName(action, player.item?.title))
        }
    }
}

/** What the control is called to a screen reader: what [action] does, and to what, the item named [title]. */
internal fun controlName(action: MainAction, title: String?): String = when {
    title == null -> action.label
    action == MainAction.Retry -> "${action.label}: $title"
    else -> "${action.label} $title"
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
