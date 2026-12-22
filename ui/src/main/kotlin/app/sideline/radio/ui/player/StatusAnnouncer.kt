package app.sideline.radio.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.Core
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.NowPlaying.Status
import kotlinx.coroutines.delay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** How long the node that says a status stays: it is a place a screen reader can focus, beside the status line itself. */
private val SAID_FOR: Duration = 4.seconds

/**
 * Tells a screen reader of the playback status ([announcement]) once for all the surfaces that show it: the player,
 * the mini player and drive mode. It draws nothing. It must be the last child over the screens, since a node that
 * others cover is left out of the accessibility tree.
 */
@Composable
internal fun StatusAnnouncer(core: Core) {
    val words by core.collectPlaying { playing -> playing.announcement() }
    words?.let { said ->
        // A new node for each status, so each is announced, as a notice is.
        key(said) {
            var saying by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) {
                delay(SAID_FOR)
                saying = false
            }
            if (saying) {
                Box(
                    Modifier.size(1.dp).semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = said
                    },
                )
            }
        }
    }
}

/**
 * What a screen reader is told as the status changes: connecting trouble, stopped, ended or not on air, in the status
 * line's words without the score or the clock. Null for any other state, an ordinary connect or rebuffer included.
 */
internal fun NowPlaying.announcement(): String? = when (status) {
    Status.Loading -> statusLine().takeIf { trouble != null }
    Status.Ended, Status.Failed, Status.NotOnAir, Status.NoLongerOnAir -> statusLine()
    Status.Idle, Status.Playing, Status.Pregame, Status.Postgame, Status.Paused -> null
}
