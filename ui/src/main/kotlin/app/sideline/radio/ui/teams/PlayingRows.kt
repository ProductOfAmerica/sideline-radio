package app.sideline.radio.ui.teams

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.ui.components.BroadcastRow
import app.sideline.radio.ui.components.RingPlayButton
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.isPlaying
import app.sideline.radio.ui.components.rowTap

// The kit's broadcast rows draw a playing replay's green ring but leave its tap to the row, which opens the player. On the
// pages that list replays, a tap on that ring pauses instead.

/**
 * [rows] under [label] as the kit's broadcastRows draws them (same keys and types), with a tap on the green pause ring of
 * the replay that is playing calling [onPause]. [playingId] is what plays, [loadedId] what the player has loaded.
 */
// Besides its own label and rows, it takes what all of a screen's lists share: what plays, the actions, the day.
@Suppress("LongParameterList")
internal fun LazyListScope.pausableRows(
    label: String?,
    rows: List<Matchup>,
    playingId: String?,
    loadedId: String?,
    actions: RowActions,
    today: ListenerDay,
    onPause: () -> Unit,
    withDay: Boolean = false,
) {
    if (rows.isEmpty()) return
    label?.let { text -> item(key = "label-$text", contentType = "label") { SectionLabel(text) } }
    items(rows, key = Matchup::id, contentType = { "broadcast-row" }) { row ->
        val tap = rowTap(row, loadedId, actions.clock.now())
        val listening = row.isPlaying(playingId)
        PauseRing(playing = listening && row.status is BroadcastStatus.Replay, onPause) {
            BroadcastRow(row, listening = listening, withDay = withDay, today = today, tap = tap, onTap = { tap?.let { chosen -> actions.onTap(row, chosen) } })
        }
    }
}

/** [row], with the ring at its end, which the kit's row draws, taking its own tap while [playing]: [onPause]. */
@Composable
internal fun PauseRing(playing: Boolean, onPause: () -> Unit, row: @Composable () -> Unit) {
    Box {
        row()
        // Over the row's own ring: kit.css's .row puts its end 20 dp in.
        if (playing) RingPlayButton(playing = true, onClick = onPause, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 20.dp))
    }
}
