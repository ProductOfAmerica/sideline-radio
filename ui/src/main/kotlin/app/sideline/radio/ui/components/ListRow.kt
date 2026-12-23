package app.sideline.radio.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.School
import app.sideline.radio.ui.theme.Sideline

// kit.css's .row: a lead column for logos or art, the text, and a time, state or control at the right. Nothing behind a
// row and nothing between rows.

/** A show's or an episode's art in a row. */
internal val ROW_ART = 40.dp

/** kit.css's .row's first column, as wide as two 30 dp logos overlapping. */
private val LEAD = 52.dp
private val GAP = 12.dp

/**
 * One row of a flat list: [lead] (logos or art) in its 52 dp column, or none, [content] (its texts; see [RowTexts]), and
 * [end] at the right, or under the texts where it would leave them too little room ([BesideOrUnder]). [onClick] makes the whole row its tap, said to screen readers as [clickLabel]. [slim] is the shorter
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
            .refreshAction()
            .then(if (onClick != null) Modifier.keptFocus().clickable(onClickLabel = clickLabel, onClick = onClick) else Modifier)
            .heightIn(min = if (slim) 52.dp else 58.dp)
            .padding(horizontal = 20.dp, vertical = if (slim) 7.dp else 9.dp),
        horizontalArrangement = Arrangement.spacedBy(GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        lead?.let { Box(Modifier.width(LEAD)) { it() } }
        BesideOrUnder(Sideline.type.rowTitle.fontSize, GAP, under = Alignment.End, Modifier.weight(1f), end, content)
    }
}

/**
 * A row's [title], up to [titleLines] lines (none for an item with no title), over its quiet [line], up to one. [below]
 * goes under both, such as a progress line. With larger text the title takes what lines it needs and the line two. A
 * title with scores is given [broken] too, its names broken between words ([ScoredNames]), and is never cut.
 */
@Composable
fun RowTexts(title: AnnotatedString?, line: String?, titleLines: Int = 2, broken: AnnotatedString? = null, below: @Composable () -> Unit = {}) {
    val type = Sideline.type
    val large = largeText()
    title?.let {
        val style = type.rowTitle.copy(color = Sideline.colors.ink)
        if (broken != null) {
            ScoredNames(whole = it, broken = broken, style = style)
        } else {
            BasicText(it, style = style, maxLines = if (large) Int.MAX_VALUE else titleLines, overflow = TextOverflow.Ellipsis, autoSize = wholeWords(style))
        }
    }
    if (!line.isNullOrEmpty()) {
        BasicText(line, style = type.rowLine.copy(color = LocalMutedInk.current), maxLines = if (large) 2 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
    below()
}

/** The favorite toggle of the school [name], its own target so it never opens what it sits on. [ink] draws it in one color, starred or not. */
@Composable
fun StarButton(starred: Boolean, name: String, onClick: () -> Unit, ink: Color? = null) {
    val toggle = hapticClick({ toggleHaptic(turnsOn = !starred) }, onClick)
    Box(Modifier.size(TOUCH_TARGET).roundClickable(toggle), contentAlignment = Alignment.Center) {
        StarIcon(starred, name, ink, Modifier.size(20.dp))
    }
}

/**
 * The favorite toggle of the school [name] at the size of the name it follows, kit.css's .tn star: for a [MatchupLockup]'s
 * trailing slot. Laid out at 16 dp only; Compose still takes a touch near it within 48 dp as its own.
 */
@Composable
fun TeamStar(starred: Boolean, name: String, onClick: () -> Unit) {
    StarIcon(starred, name, ink = null, Modifier.size(16.dp).roundClickable(hapticClick({ toggleHaptic(turnsOn = !starred) }, onClick)))
}

/** How far into its item a listener is, [fraction] from 0 to 1, under a row's texts: kit.css's .bar. */
@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier) {
    val colors = Sideline.colors
    Box(
        modifier.padding(top = 8.dp).fillMaxWidth().height(3.dp).drawBehind {
            val corner = CornerRadius(2.dp.toPx())
            drawRoundRect(colors.progressTrack, cornerRadius = corner)
            drawRoundRect(colors.ink, size = size.copy(width = size.width * fraction.coerceIn(0f, 1f)), cornerRadius = corner)
        },
    )
}

/** A row that opens a page, kit.js's chevRow: [lead] (art, or none), [title] over its quiet [line], and a chevron. Slim unless [slim] is false. */
@Composable
fun ChevronRow(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, line: String? = null, slim: Boolean = true, lead: (@Composable () -> Unit)? = null) {
    ListRow(
        modifier = modifier,
        onClick = onClick,
        slim = slim,
        lead = lead,
        end = { Icon(Icons.ChevronRight, Sideline.colors.secondary, Modifier.size(20.dp)) },
    ) {
        RowTexts(AnnotatedString(title), line, titleLines = 1)
    }
}

/** A school with its star, kit.js's schoolRow: its logo on a 40 dp disc, its name, and [StarButton]. [onClick], when given, opens its page. */
@Composable
fun SchoolRow(school: School, starred: Boolean, onStar: () -> Unit, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    ListRow(
        modifier = modifier,
        onClick = onClick,
        slim = true,
        lead = { LogoDisc(school.logoUrl, ROW_ART) },
        end = { StarButton(starred, school.name, onStar) },
    ) {
        RowTexts(AnnotatedString(school.name), line = null, titleLines = 1)
    }
}

/** One detail, kit.css's .kv: its [name] quiet at the start, its [value] at the end, a hairline above unless [first]. */
@Composable
fun KeyValueRow(name: String, value: String, modifier: Modifier = Modifier, first: Boolean = false) {
    val colors = Sideline.colors
    val style = Sideline.type.detail
    Column(modifier.padding(horizontal = 20.dp)) {
        if (!first) Hairline()
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            BasicText(name, style = style.copy(color = LocalMutedInk.current))
            val valueStyle = style.copy(color = colors.ink, textAlign = TextAlign.End)
            BasicText(value, style = valueStyle, modifier = Modifier.weight(1f), autoSize = wholeWords(valueStyle))
        }
    }
}

@Composable
private fun StarIcon(starred: Boolean, name: String, ink: Color?, modifier: Modifier) {
    Icon(
        if (starred) Icons.Star else Icons.StarOutline,
        ink ?: if (starred) Sideline.colors.ink else Sideline.colors.secondary,
        modifier,
        // Named, as a list holds many: "Add Georgia to my teams".
        contentDescription = if (starred) "Remove $name from my teams" else "Add $name to my teams",
    )
}
