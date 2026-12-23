package app.sideline.radio.ui.player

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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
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
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.hapticClick
import app.sideline.radio.ui.components.outline
import app.sideline.radio.ui.theme.Sideline
import kotlinx.datetime.TimeZone

// kit.css's .mini: 58 dp tall (miniHeight) with 10 dp corners, 6 dp in from each side of the bar it sits on, a faint white ring inside
// its edge, and a shadow cast upward only, 0 -8px 24px -6px rgba(0, 0, 0, .55), so it lifts off what scrolls under it
// but not off the bottom bar.
internal val MINI_CORNER = 10.dp
internal val MINI_INSET = 6.dp
internal val BarShape = RoundedCornerShape(MINI_CORNER)
internal val BarShadow = Shadow(radius = 24.dp, color = Color.Black, spread = (-6).dp, offset = DpOffset(x = 0.dp, y = (-8).dp), alpha = 0.55f)
private val RING = Color(0x17FFFFFF)

private val MINI_LEAST_HEIGHT = 58.dp

/** Over the title and under the status line, where the two are taller than the art. */
private val MINI_PADDING = 10.dp

/** Between the title and the status line. */
private val LINE_GAP = 2.dp

// kit.css's .mini parts: the play or pause control's 44 dp target (the art's are MiniArt.kt's).
private val CONTROL = 44.dp
private val CONTROL_ICON = 22.dp

/**
 * How tall the mini player is at this density's font scale: the mockup's height, and taller where its two lines need it.
 * The card's two ends and what the screens keep clear of it all read this.
 */
internal fun Density.miniHeight(): Dp = maxOf(MINI_LEAST_HEIGHT, Sideline.type.rowTitle.lineHeight.toDp() + LINE_GAP + Sideline.type.rowLine.lineHeight.toDp() + MINI_PADDING * 2)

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
            .height(with(LocalDensity.current) { miniHeight() })
            .outline(RING, corner = MINI_CORNER)
            .clickable(interactionSource = null, indication = CornerIndication(MINI_CORNER, palette.press), onClickLabel = "Open player", onClick = onOpen)
            .padding(start = 12.dp, end = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The mark for missing art is drawn in the muted ink, which here must read on the school's ground.
        CompositionLocalProvider(LocalMutedInk provides palette.secondary) {
            MiniArt(playingArt(player, game?.let(::teamsOf)), art)
        }
        Column(Modifier.weight(1f)) {
            MiniTitle(player.score, player.scoredTitle().orEmpty(), style = Sideline.type.rowTitle.copy(color = ink, fontSize = 13.5.sp))
            miniLine(player, clock.zone(), onAir)?.let { line ->
                BasicText(line, style = Sideline.type.rowLine.copy(color = secondary), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = LINE_GAP))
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
