package app.sideline.radio.ui.drive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sideline.radio.core.Clock
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.ui.components.Artwork
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.LogoDisc
import app.sideline.radio.ui.components.LogoPair
import app.sideline.radio.ui.components.OutlineButton
import app.sideline.radio.ui.components.OutlineInk
import app.sideline.radio.ui.components.OutlineSize
import app.sideline.radio.ui.components.PillSize
import app.sideline.radio.ui.components.PrimaryDisc
import app.sideline.radio.ui.components.PrimaryPill
import app.sideline.radio.ui.components.ShowLogo
import app.sideline.radio.ui.components.controlsBeside
import app.sideline.radio.ui.components.countsEveryTap
import app.sideline.radio.ui.components.hapticClick
import app.sideline.radio.ui.components.shortAndWide
import app.sideline.radio.ui.player.MainAction
import app.sideline.radio.ui.player.PlayingArt
import app.sideline.radio.ui.player.Transport
import app.sideline.radio.ui.player.haptic
import app.sideline.radio.ui.player.isBehindLive
import app.sideline.radio.ui.player.isOnAir
import app.sideline.radio.ui.player.mainAction
import app.sideline.radio.ui.player.playingArt
import app.sideline.radio.ui.player.scoredStatusLine
import app.sideline.radio.ui.player.scoredTitle
import app.sideline.radio.ui.player.teamsOf
import app.sideline.radio.ui.player.transport
import app.sideline.radio.ui.theme.Sideline

// kit.css's .now and .duo, at arm's length.
private val ART_SIZE = 72.dp

/** The mini player's cover corner, 7 dp at 34, at [ART_SIZE]. */
private val ART_CORNER = 15.dp
private val MAIN_SIZE = 116.dp
private val DUO_BUTTON = 60.dp
private val DUO_MIN_WIDTH = 150.dp
private val DUO_GAP = 12.dp

/** Between the game and the controls set side by side. */
private val BESIDE_GAP = 20.dp
private val TITLE_SIZE = 28.5.sp
private val TITLE_LINE = 32.sp
private val STATUS_SIZE = 22.sp

/**
 * The now-playing block on the playing game's wash: its logos, the title and status in the player's words, and the
 * player's controls for that status as the player page offers them: one white disc to play or pause, "Back 10" and
 * "Stop" under it, and "Jump to live" while behind the live edge; after a failure "Try again" takes the disc's place.
 * [playing] is the playing game's row when today's list holds it, for its logos ([playingArt]). A score's time is written in the zone
 * [clock] gives.
 */
@Composable
internal fun DriveNowPlaying(player: NowPlaying, playing: DriveRow?, clock: Clock, onMain: () -> Unit, onStop: () -> Unit, onSeekBack: () -> Unit, onGoToLive: () -> Unit) {
    if (player.id == null) {
        NothingPlaying()
        return
    }
    NowLayout(
        game = {
            NowArt(playingArt(player, playing?.row?.let(::teamsOf)))
            NowTitle(player)
            // A line tall even when empty, so the controls stay put as "Paused" comes and goes.
            NowStatus(player, clock)
        },
        controls = {
            when (val action = player.mainAction()) {
                MainAction.Retry -> RetryControls(onMain, onStop)
                MainAction.Play, MainAction.Pause -> PlayPauseControls(action, player, onMain, onStop, onSeekBack, onGoToLive)
            }
        },
    )
}

/**
 * [game] over [controls], or beside them in a window too short to stack them ([shortAndWide]), so that the disc needs no
 * scroll: in halves, but the controls never narrower than their two buttons.
 */
@Composable
private fun NowLayout(game: @Composable () -> Unit, controls: @Composable () -> Unit) {
    val block = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp)
    if (shortAndWide()) {
        Row(block, horizontalArrangement = Arrangement.spacedBy(BESIDE_GAP)) {
            // A screen reader reads each column through, rather than across the two line by line.
            val group = Modifier.semantics { isTraversalGroup = true }
            Column(group.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { game() }
            // Measured first, being unweighted, so its constraints hold the whole row and the game gets what it leaves.
            val controlsColumn = group.layout { measurable, constraints ->
                val width = controlsBeside(space = constraints.maxWidth - BESIDE_GAP.roundToPx(), least = (DUO_MIN_WIDTH * 2 + DUO_GAP).roundToPx())
                val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                layout(width, placeable.height) { placeable.place(x = 0, y = 0) }
            }
            Column(controlsColumn, horizontalAlignment = Alignment.CenterHorizontally) { controls() }
        }
    } else {
        Column(block, horizontalAlignment = Alignment.CenterHorizontally) {
            game()
            controls()
        }
    }
}

@Composable
private fun NothingPlaying() {
    BasicText(
        "Nothing playing",
        style = Sideline.type.bigHead.copy(color = LocalMutedInk.current, fontSize = TITLE_SIZE, lineHeight = TITLE_LINE, textAlign = TextAlign.Center),
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 26.dp),
    )
}

/** [artwork] at arm's length, as the mini player draws it ([playingArt]). */
@Composable
private fun NowArt(artwork: PlayingArt) {
    when (artwork) {
        is PlayingArt.Teams -> LogoPair(home = artwork.home, away = artwork.away, size = ART_SIZE, image = ART_SIZE)
        is PlayingArt.Team -> LogoDisc(artwork.logo, ART_SIZE, image = ART_SIZE)
        is PlayingArt.Crest -> ShowLogo(artwork.url, ART_SIZE)
        is PlayingArt.Cover -> Artwork(url = artwork.url, size = ART_SIZE, corner = ART_CORNER)
    }
}

@Composable
private fun NowTitle(player: NowPlaying) {
    val muted = LocalMutedInk.current
    val parts = splitScoredTitle(player.scoredTitle() ?: return, scored = player.score != null)
    val title = buildAnnotatedString {
        append(parts.lead)
        parts.trail?.let { trail -> withStyle(SpanStyle(color = muted)) { append(trail) } }
    }
    BasicText(
        title,
        // Balanced, so that a second line is a team and not its score alone.
        style = Sideline.type.bigHead.copy(color = Sideline.colors.ink, fontSize = TITLE_SIZE, lineHeight = TITLE_LINE, letterSpacing = (-0.6).sp, textAlign = TextAlign.Center, lineBreak = LineBreak.Heading),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 14.dp),
    )
}

/** The status line; while on air its first word is green and bold, the clock after it quiet. */
@Composable
private fun NowStatus(player: NowPlaying, clock: Clock) {
    val colors = Sideline.colors
    val muted = LocalMutedInk.current
    val line = player.scoredStatusLine(clock.zone()).orEmpty()
    val onAir = player.isOnAir()
    val text = remember(line, onAir, muted) {
        val state = line.substringBefore(" · ")
        buildAnnotatedString {
            if (onAir) {
                withStyle(SpanStyle(color = colors.onAir, fontWeight = FontWeight.Bold)) { append(state) }
                append(line.removePrefix(state))
            } else {
                append(line)
            }
        }
    }
    BasicText(
        text,
        style = Sideline.type.status.copy(color = muted, fontSize = STATUS_SIZE, textAlign = TextAlign.Center),
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun RetryControls(onMain: () -> Unit, onStop: () -> Unit) {
    val stop = hapticStop(onStop)
    // The one white button, in the disc's place.
    PrimaryPill(MainAction.Retry.label, onMain, Modifier.padding(top = 22.dp), icon = Icons.Retry, size = PillSize.Big, wide = true)
    OutlineButton("Stop", stop, Modifier.padding(top = 12.dp), size = OutlineSize.Big, icon = Icons.Stop, wide = true)
}

@Composable
private fun PlayPauseControls(action: MainAction, player: NowPlaying, onMain: () -> Unit, onStop: () -> Unit, onSeekBack: () -> Unit, onGoToLive: () -> Unit) {
    val transport = player.transport()
    Column(Modifier.padding(top = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PrimaryDisc(action.icon, action.label, hapticClick(action::haptic, onMain), size = MAIN_SIZE)
    }
    // The player page's transport without its seek bar and forward 30: back 10 for a stream that can be seeked and,
    // on a live window behind its edge, "Jump to live".
    Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(DUO_GAP)) {
        when (transport) {
            Transport.Unseekable -> Unit
            is Transport.LiveWindow, is Transport.OnDemand -> DuoButton("Back 10", Icons.SeekBack, onSeekBack, Modifier.countsEveryTap())
        }
        DuoButton("Stop", Icons.Stop, hapticStop(onStop))
    }
    when (transport) {
        is Transport.LiveWindow -> if (player.isBehindLive()) {
            OutlineButton("Jump to live", onGoToLive, Modifier.padding(top = 12.dp), size = OutlineSize.Big, wide = true, ink = OutlineInk.OnAir)
        }

        Transport.Unseekable, is Transport.OnDemand -> Unit
    }
}

/** [onStop], felt as a pause is. */
@Composable
private fun hapticStop(onStop: () -> Unit): () -> Unit = hapticClick(MainAction.Pause::haptic, onStop)

@Composable
private fun DuoButton(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlineButton(text, onClick, modifier.widthIn(min = DUO_MIN_WIDTH).height(DUO_BUTTON), size = OutlineSize.Big, icon = icon)
}
