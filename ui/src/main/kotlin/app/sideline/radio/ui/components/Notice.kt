package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.sideline.radio.rules.invalidTransition
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.delay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val NOTICE_SHOWN_FOR: Duration = 4.seconds
private val NOTICE_CORNER = 15.dp

/** A short line over the bottom of the screen that goes by itself after a few seconds. */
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
 * Shows [notices]' line while there is one, and lets accessibility services announce it. Placed
 * over the screen by the shell, so it moves nothing; it takes no touches, which reach what is under it.
 */
@Composable
fun NoticeLine(notices: Notices, modifier: Modifier = Modifier) {
    when (val notice = notices.current) {
        Notice.Hidden -> Unit
        is Notice.Showing -> ShownNotice(notices, notice, modifier)
    }
}

/** [notice]'s line, with the notice line's fill: the inner card colour with a 1 px edge and 14 px (15 dp) corners, no shadow. */
@Composable
private fun ShownNotice(notices: Notices, notice: Notice.Showing, modifier: Modifier) {
    // Longer for a listener who asked Android for more time to read.
    val timeout = checkNotNull(LocalAccessibilityManager.current) { "Compose on Android provides one" }
        .calculateRecommendedTimeoutMillis(NOTICE_SHOWN_FOR.inWholeMilliseconds, containsText = true)
        .milliseconds
    LaunchedEffect(notice) {
        delay(timeout)
        notices.expire(notice.serial)
    }
    // A new node for each notice, so one that replaces another is announced too.
    key(notice.serial) {
        BasicText(
            notice.text,
            style = Sideline.type.label.copy(color = Sideline.colors.ink),
            modifier = modifier
                .semantics { liveRegion = LiveRegionMode.Polite }
                .ringed(Sideline.colors.inner, corner = NOTICE_CORNER)
                .padding(horizontal = 18.dp, vertical = 12.dp),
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
