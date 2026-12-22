package app.sideline.radio.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.sideline.radio.rules.invalidTransition
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.delay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val NOTICE_SHOWN_FOR: Duration = 4.seconds

// kit.css's toast keyframes: in from 96 px up over the first 9 percent of 4.4 s, out again over 10 percent.
private val DROP = 96.dp
private const val DROP_IN_MS = 400
private const val SLIDE_OUT_MS = 440
private val TOAST_EASING = CubicBezierEasing(a = 0.2f, b = 0.8f, c = 0.2f, d = 1f)

/** A short line at the top of the screen that goes by itself after a few seconds. */
sealed interface Notice {
    data object Hidden : Notice

    /** [serial] tells this notice apart from one it replaced, whose time may still run out. */
    data class Showing(val text: String, val serial: Int) : Notice
}

sealed interface NoticeEvent {
    data class Shown(val text: String, val serial: Int) : NoticeEvent

    /** The time of the notice [serial] ran out. */
    data class Expired(val serial: Int) : NoticeEvent
}

fun Notice.after(event: NoticeEvent): Notice = when (this) {
    is Notice.Hidden -> afterWhileHidden(event)
    is Notice.Showing -> afterWhileShowing(event)
}

/** The notice the shell shows. One per activity, handed to the screens and sheets that show one. Main thread only. */
@Stable
class Notices {
    var current: Notice by mutableStateOf(Notice.Hidden)
        private set

    private var shown = 0

    fun show(text: String) {
        shown++
        current = current.after(NoticeEvent.Shown(text, shown))
    }

    internal fun expire(serial: Int) {
        current = current.after(NoticeEvent.Expired(serial))
    }
}

/**
 * Shows [notices]' line while there is one, as kit.css's toast: it drops in, holds, and slides back up. Accessibility
 * services announce it. Placed over the screen by the shell and the sheet on top, so it moves nothing; it takes no
 * touches, which reach what is under it.
 */
@Composable
fun NoticeLine(notices: Notices, modifier: Modifier = Modifier) {
    when (val notice = notices.current) {
        Notice.Hidden -> Unit
        is Notice.Showing -> ShownNotice(notices, notice, modifier)
    }
}

/** Where a [NoticeLine] goes in a box the size of the screen: centred just under the status bar, as kit.css puts its toast. */
@Composable
fun BoxScope.noticePlace(): Modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars.union(sideInsets)).padding(start = 12.dp, end = 12.dp, top = 6.dp)

/** [notice]'s line on a ringed pill, which drops in, holds while the notice is shown, and slides out before it ends. */
@Composable
private fun ShownNotice(notices: Notices, notice: Notice.Showing, modifier: Modifier) {
    // Longer for a listener who asked Android for more time to read.
    val timeout = checkNotNull(LocalAccessibilityManager.current) { "Compose on Android provides one" }
        .calculateRecommendedTimeoutMillis(NOTICE_SHOWN_FOR.inWholeMilliseconds, containsText = true)
        .milliseconds
    // A new node for each notice, so one that replaces another is announced too, and drops in again.
    key(notice.serial) {
        val shown = remember { Animatable(0f) }
        LaunchedEffect(notice) {
            shown.animateTo(1f, tween(DROP_IN_MS, easing = TOAST_EASING))
            delay(timeout)
            shown.animateTo(0f, tween(SLIDE_OUT_MS, easing = TOAST_EASING))
            notices.expire(notice.serial)
        }
        val colors = Sideline.colors
        BasicText(
            notice.text,
            style = Sideline.type.toast.copy(color = colors.ink, textAlign = TextAlign.Center),
            modifier = modifier
                .graphicsLayer {
                    translationY = -DROP.toPx() * (1 - shown.value)
                    alpha = shown.value
                }
                .semantics { liveRegion = LiveRegionMode.Polite }
                .drawBehind { drawRoundRect(colors.toast, cornerRadius = CornerRadius(size.minDimension / 2)) }
                .outline()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}

private fun Notice.Hidden.afterWhileHidden(event: NoticeEvent): Notice = when (event) {
    is NoticeEvent.Shown -> Notice.Showing(event.text, event.serial)

    // Only a notice on screen has a time to run out.
    is NoticeEvent.Expired -> invalidTransition(this, event)
}

private fun Notice.Showing.afterWhileShowing(event: NoticeEvent): Notice = when (event) {
    // In place of this one, with its own time: notices never stack.
    is NoticeEvent.Shown -> Notice.Showing(event.text, event.serial)

    // The one this replaced can run out before the screen stops its timer.
    is NoticeEvent.Expired -> if (event.serial == serial) Notice.Hidden else this
}
