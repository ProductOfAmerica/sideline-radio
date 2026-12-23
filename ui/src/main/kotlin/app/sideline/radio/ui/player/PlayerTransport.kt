package app.sideline.radio.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.IconButton
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.PrimaryDisc
import app.sideline.radio.ui.components.TOUCH_TARGET
import app.sideline.radio.ui.components.countsEveryTap
import app.sideline.radio.ui.components.hapticClick
import app.sideline.radio.ui.components.roundClickable
import app.sideline.radio.ui.theme.Sideline
import kotlin.time.Duration.Companion.seconds

/** What each skip steps: the playback service's SEEK_BACK and SEEK_FORWARD, which the lock screen and headsets use too. */
internal val SKIP = 10.seconds

// kit.css's .transport: the sleep timer at the start and stop at the end, the main disc in the middle and a skip close
// to each side of it, the two halves alike so the disc stays centered.
private val OUTER_SLOT = TOUCH_TARGET
private val MAIN_DISC = 84.dp

/** A radio stream's sides: its row has no skips. */
private val TRANSPORT_SIDES = 22.dp

/** Any other item's sides: the sleep and stop icons then line up with the ends of the times under the seek bar. */
private val SEEKING_SIDES = 12.dp

/** Between the disc's edge and a skip's target, where the row has room for it. */
private val SKIP_GAP = 8.dp

/** Between a skip's target and the button at the row's end, which the gap at the disc gives way to keep. */
private val OUTER_GAP = 16.dp

// kit.css's .seek: the arrow in a 48 dp target, and its seconds in dp so they stay inside the arrow at any font scale.
private val SKIP_ARROW = 38.dp
private val SKIP_SECONDS = 10.dp

/** The sleep timer's moon, smaller over the time left. */
private val MOON = 24.dp
private val MOON_OVER_LABEL = 20.dp

/** kit.css's .seek.off: a skip that cannot step now, such as forward at the live edge. */
private const val SKIP_OFF_ALPHA = 0.32f

/** Under this [TransportRow]'s skips lose their gaps: on each side its padding, the outer button, a gap, a skip and a gap, and the disc. */
internal val TRANSPORT_MIN_WIDTH: Dp get() = (SEEKING_SIDES + OUTER_SLOT + OUTER_GAP + TOUCH_TARGET + SKIP_GAP) * 2 + MAIN_DISC

/** The gap between the disc and each skip in a row [row] wide inside its padding: [SKIP_GAP], closing where that would leave a skip nearer than [OUTER_GAP] to the button at the row's end. */
internal fun skipGap(row: Dp): Dp = ((row - MAIN_DISC) / 2 - TOUCH_TARGET - OUTER_SLOT - OUTER_GAP).coerceIn(0.dp, SKIP_GAP)

/**
 * The row's sides for what [player] plays. Not by whether its length is known, which comes later than the item and would
 * move the row's ends as it loads.
 */
internal fun transportSides(player: NowPlaying): Dp = if (player.isRadioStream) TRANSPORT_SIDES else SEEKING_SIDES

/**
 * kit.css's .transport: back and forward [SKIP] close either side of the main disc, which does what [action] says, the
 * [sleep] timer at the start and stop at the end. A stream that cannot be seeked has no skips. Under a disc that tries
 * again, its words.
 */
@Composable
internal fun TransportRow(
    player: NowPlaying,
    action: MainAction,
    sleep: SleepShown,
    onSleepTimer: () -> Unit,
    onSeekBack: () -> Unit,
    onPlayPause: () -> Unit,
    onRetry: () -> Unit,
    onSeekForward: () -> Unit,
    onStop: () -> Unit,
) {
    val sides = transportSides(player)
    Column(Modifier.fillMaxWidth().padding(start = sides, end = sides, top = 26.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = skipGap(maxWidth)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SleepButton(sleep, onSleepTimer)
                DiscAndSkips(player, gap, onSeekBack, onSeekForward) { MainDisc(action, onPlayPause, onRetry) }
                IconButton(Icons.Stop, "Stop", hapticClick(MainAction.Pause::haptic, onStop), size = 24.dp)
            }
        }
        // The disc says it to a screen reader already.
        if (action == MainAction.Retry) {
            BasicText(
                action.label,
                style = Sideline.type.status.copy(color = Sideline.colors.ink, textAlign = TextAlign.Center),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clearAndSetSemantics {},
            )
        }
    }
}

/** [disc] in the middle of what the row has left, and where [player] can seek, a skip [gap] off each side of it. */
@Composable
private fun RowScope.DiscAndSkips(player: NowPlaying, gap: Dp, onSeekBack: () -> Unit, onSeekForward: () -> Unit, disc: @Composable () -> Unit) {
    if (player.transport() == Transport.Unseekable) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { disc() }
        return
    }
    Spacer(Modifier.weight(1f))
    SkipButton(Icons.SeekBack, "Back ${SKIP.inWholeSeconds} seconds", enabled = player.canSeekBack(), onSeekBack)
    Box(Modifier.padding(horizontal = gap)) { disc() }
    SkipButton(Icons.SeekForward, "Forward ${SKIP.inWholeSeconds} seconds", enabled = player.canSeekForward(), onSeekForward)
    Spacer(Modifier.weight(1f))
}

/** The moon, with the time left under it while a timer runs. */
@Composable
private fun SleepButton(sleep: SleepShown, onClick: () -> Unit) {
    val ink = Sideline.colors.ink
    Column(
        Modifier.size(OUTER_SLOT).roundClickable(onClick).semantics { contentDescription = sleep.description },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Moon, ink, Modifier.size(if (sleep.label == null) MOON else MOON_OVER_LABEL))
        sleep.label?.let {
            BasicText(
                it,
                style = Sideline.type.caption.copy(color = ink, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

/** The white disc, which tries again after [MainAction.Retry] and otherwise plays or pauses. */
@Composable
private fun MainDisc(action: MainAction, onPlayPause: () -> Unit, onRetry: () -> Unit) {
    when (action) {
        MainAction.Retry -> PrimaryDisc(Icons.Retry, action.label, onRetry, MAIN_DISC)
        MainAction.Play, MainAction.Pause -> PrimaryDisc(action.icon, action.label, hapticClick(action::haptic, onPlayPause), MAIN_DISC)
    }
}

/** A skip of [SKIP], its [arrow] with the seconds inside, said as [description]. One not [enabled] is dimmed and says nothing. */
@Composable
private fun SkipButton(arrow: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    val ink = Sideline.colors.ink
    val tint = if (enabled) ink else ink.copy(alpha = SKIP_OFF_ALPHA)
    Box(
        Modifier
            .size(TOUCH_TARGET)
            .countsEveryTap()
            .then(if (enabled) Modifier.roundClickable(onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(arrow, tint, Modifier.size(SKIP_ARROW), contentDescription = if (enabled) description else null)
        BasicText(
            SKIP.inWholeSeconds.toString(),
            style = Sideline.type.status.copy(color = tint, fontSize = with(LocalDensity.current) { SKIP_SECONDS.toSp() }),
            modifier = Modifier.padding(top = 2.dp).clearAndSetSemantics {},
        )
    }
}
