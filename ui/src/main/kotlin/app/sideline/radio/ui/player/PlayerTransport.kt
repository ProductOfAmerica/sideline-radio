package app.sideline.radio.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
private val SKIP = 10.seconds

// kit.css's .transport: an outer slot each side (the sleep timer in the first, stop in the last), a skip slot inside
// each, and the main disc in the middle, so the disc stays centered whichever slots hold a button.
private val OUTER_SLOT = TOUCH_TARGET
private val SKIP_SLOT = 56.dp
private val MAIN_DISC = 84.dp
private val TRANSPORT_SIDES = 22.dp

// kit.css's .seek: the arrow in a 48 dp target, and its seconds in dp so they stay inside the arrow at any font scale.
private val SKIP_ARROW = 38.dp
private val SKIP_SECONDS = 10.dp

/** The sleep timer's moon, smaller over the time left. */
private val MOON = 24.dp
private val MOON_OVER_LABEL = 20.dp

/** kit.css's .seek.off: a skip that cannot step now, such as forward at the live edge. */
private const val SKIP_OFF_ALPHA = 0.32f

/** Under this [TransportRow]'s disc is squeezed: its padding, the two outer slots, the two skip slots and the disc. */
internal val TRANSPORT_MIN_WIDTH: Dp get() = (TRANSPORT_SIDES + OUTER_SLOT + SKIP_SLOT) * 2 + MAIN_DISC

/**
 * kit.css's .transport: back and forward [SKIP] either side of the main disc, which does what [action] says, the [sleep]
 * timer at the start and stop at the end. A stream that cannot be seeked leaves the skips' slots empty. Under a disc that
 * tries again, its words.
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
    val seekable = player.transport() != Transport.Unseekable
    Column(Modifier.fillMaxWidth().padding(start = TRANSPORT_SIDES, end = TRANSPORT_SIDES, top = 26.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SleepButton(sleep, onSleepTimer)
            SkipSlot(Icons.SeekBack, "Back ${SKIP.inWholeSeconds} seconds", shown = seekable, enabled = player.canSeekBack(), onSeekBack)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { MainDisc(action, onPlayPause, onRetry) }
            SkipSlot(Icons.SeekForward, "Forward ${SKIP.inWholeSeconds} seconds", shown = seekable, enabled = player.canSeekForward(), onSeekForward)
            IconButton(Icons.Stop, "Stop", onStop, size = 24.dp)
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

/**
 * A skip's slot, empty unless [shown]: a skip of [SKIP], its [arrow] with the seconds inside, said as [description].
 * One not [enabled] is dimmed and says nothing.
 */
@Composable
private fun SkipSlot(arrow: ImageVector, description: String, shown: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.width(SKIP_SLOT), contentAlignment = Alignment.Center) {
        if (shown) SkipButton(arrow, description, enabled, onClick)
    }
}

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
