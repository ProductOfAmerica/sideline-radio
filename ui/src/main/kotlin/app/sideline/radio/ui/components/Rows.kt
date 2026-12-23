package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.HeardSoFar
import app.sideline.radio.data.Matchup
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.ui.theme.Sideline

// A broadcast as a row of a flat list (ListRow.kt): its logos, its names and line, and at its end its start, its state or
// the ring play button.

/** Each disc of a row's logo pair: kit.css's .row logos. */
internal val ROW_LOGO_DISC = 30.dp

/** The game clock or a day over or under a start: kit.css's .when u + span. */
private val TAG_GAP = 3.dp

private val DOT = 6.dp

/** kit.css's .when for a word in place of a start ("Time TBD"): 13 px against a start's 15. */
private val WORD_SIZE = 13.sp

/**
 * [rows] under [label] (none when it is null), or nothing when there are none. Keyed by id, so a broadcast may be in one
 * group of a list only. [mine] puts the star of "My teams" before the label, [withDay] the day over a start, for a list
 * that spans days. [player] says which row is heard, can be paused and is loaded: see [PlayerIds]. [today] is the day,
 * and its zone, the rows' days, starts and dates are written from.
 */
// Besides its own label and rows, each list takes what all of its screen's lists share: what plays, the actions, the day.
@Suppress("LongParameterList")
fun LazyListScope.broadcastRows(
    label: String?,
    rows: List<Matchup>,
    player: PlayerIds,
    actions: RowActions,
    today: ListenerDay,
    mine: Boolean = false,
    withDay: Boolean = false,
) {
    if (rows.isEmpty()) return
    label?.let { text -> item(key = "label-$text", contentType = "label") { SectionLabel(text, starred = mine) } }
    items(rows, key = Matchup::id, contentType = { "broadcast-row" }) { row ->
        // Read as the row is drawn: a row is drawn again when its status changes, as at its window's opening.
        val tap = rowTap(row, player.loaded, actions.clock.now())
        BroadcastRow(row, player, withDay = withDay, today = today, tap = tap, onTap = { tap?.let { chosen -> actions.onTap(row, chosen) } }, onPause = actions.onPause, onPlayLoaded = actions.onPlayLoaded)
    }
}

/**
 * One broadcast: a game's two logos and "Home v Away" (with the scores once there are any), a show's school logo and
 * title, the line under them, and at the right its start, state or a replay's play ring. [tap] is what a tap on it does
 * ([rowTap]), and [onTap] does it; a row with none is not a tap target. It says Listening while [player] hears it, and the
 * ring of a replay it can pause calls [onPause], and of the loaded one that is stopped [onPlayLoaded]. A replay's row
 * says what was heard of it ([LocalHeard]), by its own id: a tap on it plays that crew's call, whatever was heard of another's.
 */
@Composable
fun BroadcastRow(row: Matchup, player: PlayerIds, withDay: Boolean, today: ListenerDay, tap: RowTap?, onTap: () -> Unit, onPause: () -> Unit, onPlayLoaded: () -> Unit) {
    val muted = LocalMutedInk.current
    val title = remember(row, muted) { rowNames(row, unbreakable = true, muted = muted) }
    val broken = remember(row, muted) { brokenNames(row, muted) }
    val line = remember(row, today) { rowLine(row, today) }
    val listening = row.isPlaying(player.listening)
    val pausable = row.isPlaying(player.pausable)
    val end = remember(row, listening, pausable, withDay, today) { rowEnd(row, listening = listening, pausable = pausable, withDay = withDay, today = today) }
    val feltTap = hapticClick({ tapHaptic(tap) }, onTap)
    val heard = if (row.status is BroadcastStatus.Replay) LocalHeard.current[row.id] else null
    if (row.status is BroadcastStatus.Replay) row.streamUrl?.let { stream -> RowAddress(stream) }
    ListRow(
        onClick = if (tap != null) feltTap else null,
        clickLabel = tap?.label,
        lead = { BroadcastArt(row) },
        end = { RowEndMark(end, loaded = row.isPlaying(player.loaded), onPause, onPlayLoaded) },
    ) {
        RowTexts(title, heardLine(line, heard), lineLines = heardLineLimit(heard), broken = broken) { (heard as? HeardSoFar.Part)?.let { ProgressLine(it.fraction) } }
    }
}

/** Whether [playingId] matches this row or one of its linked crews. */
fun Matchup.isPlaying(playingId: String?): Boolean = playingId != null && (playingId == id || crews.any { it.id == playingId })

/**
 * Whether [player] has this row's broadcast loaded, or one of the [Matchup.crews] listed under it
 * (started from the widget, a team page or a reminder): a tap then opens the player rather than switching crews.
 */
fun Matchup.isLoadedIn(player: NowPlaying): Boolean = isPlaying(player.id)

/** The logos [BroadcastRow] shows for this row, in its order: what a list preloads and the launch warms. */
fun Matchup.rowLogos(): List<String> = listOfNotNull(home.logoUrl, away?.logoUrl)

/** [text] after a small dot in [color]: kit.css's .onair and the lockup's .over.g. */
@Composable
fun DotLabel(text: String, color: Color, style: TextStyle, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(DOT).drawBehind { drawRoundRect(color, cornerRadius = CornerRadius(size.minDimension / 2)) })
        Spacer(Modifier.width(DOT))
        BasicText(text.uppercase(), style = style.copy(color = color), maxLines = 1)
    }
}

/** A game's two logos, or a show's school logo. */
@Composable
private fun BroadcastArt(row: Matchup) {
    val away = row.away
    if (away != null) LogoPair(home = row.home.logoUrl, away = away.logoUrl, size = ROW_LOGO_DISC) else ShowLogo(row.home.logoUrl, ROW_ART)
}

/** The right end of a broadcast row, as kit.js's when() draws it; a replay's ring is [PlayRing]. */
@Composable
private fun RowEndMark(end: RowEnd, loaded: Boolean, onPause: () -> Unit, onPlayLoaded: () -> Unit) {
    val colors = Sideline.colors
    val type = Sideline.type
    val muted = LocalMutedInk.current
    when (end) {
        is RowEnd.OnAir -> Column(horizontalAlignment = Alignment.End) {
            DotLabel(if (end.listening) "Listening" else "On air", if (end.held) muted else colors.onAir, type.state)
            end.clock?.let { Tag(it, muted, Modifier.padding(top = TAG_GAP)) }
        }

        RowEnd.Final -> BasicText("FINAL", style = type.state.copy(color = muted), maxLines = 1)

        is RowEnd.Start -> StartMark(end)

        is RowEnd.Untimed -> Column(horizontalAlignment = Alignment.End) {
            end.day?.let { Tag(it, muted, Modifier.padding(bottom = TAG_GAP)) }
            BasicText(end.word, style = type.time.copy(color = colors.ink, fontSize = WORD_SIZE), maxLines = 1)
        }

        is RowEnd.Replay -> PlayRing(end.playing, loaded, onPause, onPlayLoaded)
    }
}

/** A start at a row's end: its day over it for a list that spans days, the time with its "pm", and PREGAME once open. */
@Composable
private fun StartMark(end: RowEnd.Start) {
    val colors = Sideline.colors
    val type = Sideline.type
    val muted = LocalMutedInk.current
    Column(horizontalAlignment = Alignment.End) {
        end.day?.let { Tag(it, muted, Modifier.padding(bottom = TAG_GAP)) }
        Row {
            BasicText(end.time, style = type.time.copy(color = colors.ink), maxLines = 1, modifier = Modifier.alignByBaseline())
            BasicText(end.marker, style = type.timeMarker.copy(color = muted), maxLines = 1, modifier = Modifier.alignByBaseline().padding(start = 2.dp))
        }
        if (end.pregame) Tag("Pregame", colors.onAir, Modifier.padding(top = TAG_GAP))
    }
}

/** A small capitals line at the end of a row: a day, the game clock, PREGAME. */
@Composable
private fun Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    BasicText(text.uppercase(), style = Sideline.type.tag.copy(color = color), maxLines = 1, modifier = modifier)
}
