package app.sideline.radio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.School
import app.sideline.radio.data.headline
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.rules.dayAndTime
import app.sideline.radio.ui.theme.Sideline
import kotlin.math.hypot

/** A row's end padding where it has a [PlayButton], a filled disc of the touch size: as far from the panel's edge as the logo is at the other end, where it was 2 dp. */
internal val PLAY_BUTTON_END = 11.dp

private val ROW_INSET = 4.4.dp

/**
 * A line box as CSS draws one: the line height's extra space split evenly above and below the text.
 * Compose's default (Trim.Both) drops that space above a first line and below a last one, so a
 * single line is only its font's own height.
 */
private val LINE_BOX = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
private val ROW_TITLE_STYLE = Sideline.type.label.copy(color = Sideline.colors.ink, lineHeight = 19.75.sp, lineHeightStyle = LINE_BOX)
private val ROW_META_STYLE = Sideline.type.caption.copy(color = Sideline.colors.secondary, lineHeight = 16.5.sp, lineHeightStyle = LINE_BOX)
private val ROW_STATUS_STYLE = Sideline.type.caption.copy(color = Sideline.colors.ink, fontWeight = FontWeight.Medium, lineHeight = 17.25.sp, lineHeightStyle = LINE_BOX)

// The redesign's broadcast rows (the spec's frames 1 to 4, 7 and 14): the teams' logos, "Home v Away",
// a line saying whose call it is, the status, and the row's buttons. A tap on the row plays it.

/**
 * [rows] on one panel under [label] (none when it is null), or nothing when there are none. Keyed by
 * id, so a broadcast may be in one group of a list only. [mine] puts the star of "My teams" before the
 * label, [withDay] the day before a start ([dayAndTime]), for a group that spans days. [starred] is the listener's
 * teams, which the rows' stars show. [today] is the day, and its zone, the rows' days, starts and dates are written from.
 */
// Besides its own label and rows, each list takes what all of its screen's lists share: what plays, the stars, the actions, the day.
@Suppress("LongParameterList")
fun LazyListScope.compactRows(
    label: String?,
    rows: List<Matchup>,
    playingId: String?,
    starred: Set<String>,
    actions: RowActions,
    today: ListenerDay,
    mine: Boolean = false,
    withDay: Boolean = false,
) {
    if (rows.isEmpty()) return
    label?.let { item(key = "label-$it", contentType = "label") { if (mine) StarredLabel(it) else SectionLabel(it) } }
    panelRows(rows, key = Matchup::id, contentType = { "compact-row" }) { row ->
        CompactRow(
            row,
            listening = row.isPlaying(playingId),
            withDay = withDay,
            starred = row.school?.let { school -> school.id in starred } == true,
            onOpen = { actions.onOpen(row) },
            onStar = actions.onStar,
            onInfo = { actions.onInfo(row) },
            today = today,
        )
    }
}

/** What a row does: a tap on it, its star, and its details button. */
data class RowActions(val onOpen: (Matchup) -> Unit, val onStar: (School) -> Unit, val onInfo: (Matchup) -> Unit)

/** Whether [playingId] matches this row or one of its linked crews. */
fun Matchup.isPlaying(playingId: String?): Boolean = playingId != null && (playingId == id || crews.any { it.id == playingId })

/**
 * Whether [player] has this row's broadcast loaded, or one of the [Matchup.crews] listed under it
 * (started from the widget, a team page or a reminder): the row then reads as listened to, and a tap
 * opens the player rather than switching crews.
 */
fun Matchup.isLoadedIn(player: NowPlaying): Boolean = player.id == id || crews.any { it.id == player.id }

/** The logos [CompactRow] shows for this row, in its order: what a list preloads and the launch warms. */
fun Matchup.rowLogos(): List<String> = listOfNotNull(home.logoUrl, away?.logoUrl)

/**
 * One broadcast; a tap on it calls [onOpen]. A game shows both teams' logos and "Home v Away", with
 * the score once there is one; a show, its school's logo, its title and its school. A live broadcast
 * has the star of the school whose broadcast it is ([starred], [onStar]) and, for a game, the
 * details button ([onInfo]); a replay has a play button instead, which does what a tap on the row does.
 */
@Composable
fun CompactRow(
    row: Matchup,
    listening: Boolean,
    withDay: Boolean,
    starred: Boolean,
    onOpen: () -> Unit,
    onStar: (School) -> Unit,
    onInfo: () -> Unit,
    today: ListenerDay,
) {
    // The spec's gameRow: 4 px above and below, 4 px more around the text, and lines 18, 15 and 15.75 px
    // tall (1.5 times their size) with 1 px before the status: 65.75 px, 72 dp at 360 dp to its 328 px.
    // Each line keeps its whole line height through LINE_BOX; without it the row is 60.5 dp.
    val hasPlayButton = row.status is BroadcastStatus.Replay && row.streamUrl != null
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = row.streamUrl != null, onClick = onOpen)
            .padding(start = 11.dp, end = if (hasPlayButton) PLAY_BUTTON_END else 2.dp, top = ROW_INSET, bottom = ROW_INSET),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).padding(vertical = ROW_INSET), verticalAlignment = Alignment.CenterVertically) {
            val away = row.away
            if (away != null) Badges(home = row.home.logoUrl, away = away.logoUrl) else Art(row.home.logoUrl)
            RowTexts(row, listening, withDay, today, Modifier.weight(1f).padding(start = 9.dp))
        }
        Spacer(Modifier.width(4.dp))
        RowTrailing(row, starred, onOpen, onStar, onInfo)
    }
}

/**
 * A row's second line: for a game whose call it is, its sport and tournament; a show has none of its own, so its
 * school, and blank when it names none. Also the top of Live's hero card.
 */
fun rowMeta(row: Matchup): String {
    val parts = if (row.away != null) listOfNotNull(row.crew, row.genderedSport?.label, row.game?.tournament) else listOfNotNull(row.home.name)
    return parts.joinToString(" · ")
}

/** The favorite toggle of the school [name], its own target so it never opens what it sits on. [ink] draws it in one color, starred or not, on a fill of its own. */
@Composable
fun StarButton(starred: Boolean, name: String, onClick: () -> Unit, ink: Color? = null) {
    Box(Modifier.size(TOUCH_TARGET).roundClickable(onClick), contentAlignment = Alignment.Center) {
        Icon(
            if (starred) Icons.Star else Icons.StarOutline,
            ink ?: if (starred) Sideline.colors.ink else Sideline.colors.secondary,
            Modifier.size(20.dp),
            // Named, as a list holds many: "Add Georgia to my teams".
            contentDescription = if (starred) "Remove $name from my teams" else "Add $name to my teams",
        )
    }
}

/** A round play button at the end of a row, for what plays at once: a replay or an episode. */
@Composable
fun PlayButton(onClick: () -> Unit) {
    Box(
        Modifier.size(TOUCH_TARGET).background(Sideline.colors.inner, CircleShape).roundClickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Play, Sideline.colors.ink, Modifier.size(16.dp), contentDescription = "Play")
    }
}

/**
 * Scales an image so that its whole rectangle fits in the circle its box holds: its diagonal is the
 * box's shorter side. A square logo is drawn at about 0.7 of the circle, a wide one wider than that.
 */
internal object InsideCircle : ContentScale {
    override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor {
        val scale = minOf(dstSize.width, dstSize.height) / hypot(srcSize.width, srcSize.height)
        return ScaleFactor(scale, scale)
    }
}

@Composable
private fun InfoButton(description: String, onClick: () -> Unit) {
    Box(Modifier.size(TOUCH_TARGET).roundClickable(onClick), contentAlignment = Alignment.Center) {
        Icon(Icons.Info, Sideline.colors.secondary, Modifier.size(18.dp), contentDescription = description)
    }
}

/** A row's three lines: the names, the meta line, and the status. */
@Composable
private fun RowTexts(row: Matchup, listening: Boolean, withDay: Boolean, today: ListenerDay, modifier: Modifier) {
    val title = remember(row) { rowNames(row) }
    val meta = remember(row) { rowMeta(row) }
    val status = remember(row, listening, withDay, today) { rowStatus(row, listening, withDay, today) }
    Column(modifier) {
        BasicText(title, style = ROW_TITLE_STYLE, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicText(meta, style = ROW_META_STYLE, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicText(status, style = ROW_STATUS_STYLE, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
    }
}

/** A row's buttons: a replay's play button; a live broadcast's star and, for a game, details. */
@Composable
private fun RowTrailing(row: Matchup, starred: Boolean, onOpen: () -> Unit, onStar: (School) -> Unit, onInfo: () -> Unit) {
    when (row.status) {
        is BroadcastStatus.Replay -> if (row.streamUrl != null) PlayButton(onOpen) else Spacer(Modifier.size(TOUCH_TARGET))

        is BroadcastStatus.OnAir, is BroadcastStatus.Final, is BroadcastStatus.NotStarted, is BroadcastStatus.Untimed -> {
            val school = row.school
            if (school != null) StarButton(starred, school.name, onClick = { onStar(school) }) else Spacer(Modifier.size(TOUCH_TARGET))
            // A show has no game details to open. Its place stays, so the stars line up.
            if (row.away != null) InfoButton("Details of ${row.headline}", onInfo) else Spacer(Modifier.size(TOUCH_TARGET))
        }
    }
}
