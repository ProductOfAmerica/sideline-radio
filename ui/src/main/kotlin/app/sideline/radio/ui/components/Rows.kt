package app.sideline.radio.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.Matchup
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.ui.theme.Sideline

// kit.css's .row: a lead column for logos or art, the text, and a time, state or control at the right. Nothing behind a
// row and nothing between rows.

/** kit.css's .row's first column, as wide as two 30 dp logos overlapping. */
private val LEAD = 52.dp
private val GAP = 12.dp
private val ROW_LOGO_DISC = 30.dp

/** A show's or an episode's art in a row. */
internal val ROW_ART = 40.dp

/** The game clock or a day over or under a start: kit.css's .when u + span. */
private val TAG_GAP = 3.dp

private val DOT = 6.dp

/** kit.css's .when for a word in place of a start ("Time TBD"): 13 px against a start's 15. */
private val WORD_SIZE = 13.sp

/**
 * One row of a flat list: [lead] (logos or art) in its 52 dp column, or none, [content] (its texts; see [RowTexts]), and
 * [end] at the right. [onClick] makes the whole row its tap, said to screen readers as [clickLabel]. [slim] is the shorter
 * row of kit.css's .row.slim, for a row of one line.
 */
@Composable
fun ListRow(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    clickLabel: String? = null,
    slim: Boolean = false,
    lead: (@Composable () -> Unit)? = null,
    end: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClickLabel = clickLabel, onClick = onClick) else Modifier)
            .heightIn(min = if (slim) 52.dp else 58.dp)
            .padding(horizontal = 20.dp, vertical = if (slim) 7.dp else 9.dp),
        horizontalArrangement = Arrangement.spacedBy(GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        lead?.let { Box(Modifier.width(LEAD)) { it() } }
        Column(Modifier.weight(1f), content = content)
        end()
    }
}

/**
 * A row's [title], up to [titleLines] lines, over its quiet [line], up to one. [below] goes under both, such as a progress
 * line.
 */
@Composable
fun RowTexts(title: AnnotatedString, line: String?, titleLines: Int = 2, below: @Composable () -> Unit = {}) {
    val type = Sideline.type
    val colors = Sideline.colors
    BasicText(title, style = type.rowTitle.copy(color = colors.ink), maxLines = titleLines, overflow = TextOverflow.Ellipsis)
    if (!line.isNullOrEmpty()) {
        BasicText(line, style = type.rowLine.copy(color = colors.secondary), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
    below()
}

/**
 * [rows] under [label] (none when it is null), or nothing when there are none. Keyed by id, so a broadcast may be in one
 * group of a list only. [mine] puts the star of "My teams" before the label, [withDay] the day over a start, for a list
 * that spans days. [playingId] is what plays, [loadedId] what the player has loaded, playing or not: see [rowTap]. [today]
 * is the day, and its zone, the rows' days, starts and dates are written from.
 */
// Besides its own label and rows, each list takes what all of its screen's lists share: what plays, the actions, the day.
@Suppress("LongParameterList")
fun LazyListScope.broadcastRows(
    label: String?,
    rows: List<Matchup>,
    playingId: String?,
    loadedId: String?,
    actions: RowActions,
    today: ListenerDay,
    mine: Boolean = false,
    withDay: Boolean = false,
) {
    if (rows.isEmpty()) return
    label?.let { item(key = "label-$it", contentType = "label") { SectionLabel(it, starred = mine) } }
    items(rows, key = Matchup::id, contentType = { "broadcast-row" }) { row ->
        val tap = rowTap(row, loadedId)
        BroadcastRow(row, listening = row.isPlaying(playingId), withDay = withDay, today = today, tap = tap, onTap = { tap?.let { actions.onTap(row, it) } })
    }
}

/**
 * One broadcast: a game's two logos and "Home v Away" (with the scores once there are any), a show's school logo and
 * title, the line under them, and at the right its start, state or a replay's play ring. [tap] is what a tap on it does
 * ([rowTap]), and [onTap] does it; a row with none is not a tap target.
 */
@Composable
fun BroadcastRow(row: Matchup, listening: Boolean, withDay: Boolean, today: ListenerDay, tap: RowTap?, onTap: () -> Unit) {
    val title = remember(row) { rowNames(row, unbreakable = true) }
    val line = remember(row, today) { rowLine(row, today) }
    val end = remember(row, listening, withDay, today) { rowEnd(row, listening, withDay, today) }
    ListRow(
        onClick = if (tap != null) onTap else null,
        clickLabel = tap?.label,
        lead = { BroadcastArt(row) },
        end = { RowEndMark(end) },
    ) {
        RowTexts(title, line)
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

/** The favorite toggle of the school [name], its own target so it never opens what it sits on. [ink] draws it in one color, starred or not. */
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
    Box(Modifier.size(TOUCH_TARGET).roundClickable(onClick).semantics { contentDescription = "Play" }, contentAlignment = Alignment.Center) {
        RingPlay(playing = false)
    }
}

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
    if (away != null) LogoPair(row.home.logoUrl, away.logoUrl, ROW_LOGO_DISC) else ShowLogo(row.home.logoUrl, ROW_ART)
}

/** The right end of a broadcast row, as kit.js's when() draws it. */
@Composable
private fun RowEndMark(end: RowEnd) {
    val colors = Sideline.colors
    val type = Sideline.type
    when (end) {
        is RowEnd.OnAir -> Column(horizontalAlignment = Alignment.End) {
            DotLabel(if (end.listening) "Listening" else "On air", if (end.held) colors.secondary else colors.onAir, type.state)
            end.clock?.let { Tag(it, colors.secondary, Modifier.padding(top = TAG_GAP)) }
        }

        RowEnd.Final -> BasicText("FINAL", style = type.state.copy(color = colors.secondary), maxLines = 1)

        is RowEnd.Start -> Column(horizontalAlignment = Alignment.End) {
            end.day?.let { Tag(it, colors.secondary, Modifier.padding(bottom = TAG_GAP)) }
            Row {
                BasicText(end.time, style = type.time.copy(color = colors.ink), maxLines = 1, modifier = Modifier.alignByBaseline())
                BasicText(end.marker, style = type.timeMarker.copy(color = colors.secondary), maxLines = 1, modifier = Modifier.alignByBaseline().padding(start = 2.dp))
            }
            if (end.pregame) Tag("Pregame", colors.onAir, Modifier.padding(top = TAG_GAP))
        }

        is RowEnd.Untimed -> Column(horizontalAlignment = Alignment.End) {
            end.day?.let { Tag(it, colors.secondary, Modifier.padding(bottom = TAG_GAP)) }
            BasicText(end.word, style = type.time.copy(color = colors.ink, fontSize = WORD_SIZE), maxLines = 1)
        }

        is RowEnd.Replay -> RingPlay(end.playing)
    }
}

/** A small capitals line at the end of a row: a day, the game clock, PREGAME. */
@Composable
private fun Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    BasicText(text.uppercase(), style = Sideline.type.tag.copy(color = color), maxLines = 1, modifier = modifier)
}
