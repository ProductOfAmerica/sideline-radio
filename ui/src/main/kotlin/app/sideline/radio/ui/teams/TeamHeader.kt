package app.sideline.radio.ui.teams

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.ByStatus
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.BackButton
import app.sideline.radio.ui.components.DotLabel
import app.sideline.radio.ui.components.HERO_LOGO
import app.sideline.radio.ui.components.LocalMutedInk
import app.sideline.radio.ui.components.LogoDisc
import app.sideline.radio.ui.components.StarButton
import app.sideline.radio.ui.components.lines
import app.sideline.radio.ui.components.refreshAction
import app.sideline.radio.ui.components.wholeWords
import app.sideline.radio.ui.theme.Sideline

/** kit.css's .teamhead logo. */
private val HEAD_LOGO = 84.dp

/** The logo where the head shares the top line with the way back and the star. */
private val LINE_LOGO = 44.dp

/**
 * The page's top: [bar], the way back and the star, then [head]. In a [wide] window the top line holds the head too, and
 * the head's own item stays, empty, so that every item keeps its place as the window turns.
 */
internal fun LazyListScope.headItems(wide: Boolean, head: @Composable (inLine: Boolean) -> Unit, bar: @Composable (head: (@Composable () -> Unit)?) -> Unit) {
    item(key = "header", contentType = "header") {
        val inLine: (@Composable () -> Unit)? = if (wide) ({ head(true) }) else null
        bar(inLine)
    }
    item(key = "head", contentType = "head") { if (!wide) head(false) }
}

/** kit.css's .top.back: the way back at the left, the school's star at the right, and between them [head] when given. */
@Composable
internal fun TopBar(name: String, page: SchoolPage, onBack: () -> Unit, onStar: () -> Unit, head: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 2.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BackButton(onBack)
        Box(Modifier.weight(1f)) { head?.invoke() }
        when (page) {
            // No star until it can be drawn right; the back button keeps the row's height.
            SchoolPage.Reading -> Unit

            // One call site, so a toggle updates the button rather than replacing it (and its focus).
            is SchoolPage.Shown -> StarButton(page.favorite, name, onStar)
        }
    }
}

/** kit.css's .teamhead: the logo, and beside it the name over what is on air. [inLine] on the top line, the logo smaller. */
@Composable
internal fun Head(name: String, logoUrl: String?, page: SchoolPage, inLine: Boolean = false) {
    val around = if (inLine) Modifier.padding(start = 8.dp, end = 8.dp) else Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp)
    Row(around, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        LogoDisc(logoUrl, if (inLine) LINE_LOGO else HEAD_LOGO, image = HERO_LOGO)
        // Read as one: on the top line the status under the name would otherwise be read after the star.
        Column(Modifier.weight(1f).semantics { isTraversalGroup = true }) {
            val style = Sideline.type.title.copy(color = Sideline.colors.ink)
            BasicText(name, Modifier.refreshAction(), style = style, maxLines = lines(2), overflow = TextOverflow.Ellipsis, autoSize = wholeWords(style))
            Box(Modifier.padding(top = if (inLine) 2.dp else 6.dp)) { BroadcastsStatus(page) }
        }
    }
}

/** The status line for today's [broadcasts]. A pregame is listed under "later", as its game is, yet its broadcast is on the air. */
internal fun statusOf(broadcasts: ByStatus): StatusText = when {
    broadcasts.onAir.isNotEmpty() -> StatusText("On air now", live = true)
    broadcasts.later.any { row -> row.status is BroadcastStatus.Pregame } -> StatusText("Pregame on air", live = true)
    broadcasts.later.isNotEmpty() -> StatusText("On air later today", live = false)
    broadcasts.finished.isNotEmpty() -> StatusText("Nothing more on air today", live = false)
    else -> StatusText("Nothing on air today", live = false)
}

/** What the status line says, and whether it is drawn as live. */
internal data class StatusText(val text: String, val live: Boolean)

@Composable
private fun BroadcastsStatus(page: SchoolPage) {
    val status = when (page) {
        SchoolPage.Reading -> StatusText("Loading broadcasts", live = false)
        is SchoolPage.Shown -> broadcastsStatus(page.today)
    }
    if (status.live) {
        DotLabel(status.text, Sideline.colors.onAir, Sideline.type.state)
    } else {
        BasicText(status.text, style = Sideline.type.status.copy(color = LocalMutedInk.current))
    }
}

private fun broadcastsStatus(today: Load<SchoolToday>): StatusText = when (today) {
    Load.Loading -> StatusText("Loading broadcasts", live = false)
    is Load.Failed -> StatusText("Could not load broadcasts", live = false)
    is Load.Loaded -> statusOf(today.value.day)
}
