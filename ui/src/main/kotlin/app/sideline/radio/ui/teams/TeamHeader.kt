package app.sideline.radio.ui.teams

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import app.sideline.radio.ui.theme.Sideline

/** kit.css's .teamhead logo. */
private val HEAD_LOGO = 84.dp

/** kit.css's .top.back: the way back at the left, the school's star at the right. */
@Composable
internal fun TopBar(name: String, page: SchoolPage, onBack: () -> Unit, onStar: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 2.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BackButton(onBack)
        Spacer(Modifier.weight(1f))
        when (page) {
            // No star until it can be drawn right; the back button keeps the row's height.
            SchoolPage.Reading -> Unit

            // One call site, so a toggle updates the button rather than replacing it (and its focus).
            is SchoolPage.Shown -> StarButton(page.favorite, name, onStar)
        }
    }
}

/** kit.css's .teamhead: the logo, and beside it the name over what is on air. */
@Composable
internal fun Head(name: String, logoUrl: String?, page: SchoolPage) {
    Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        LogoDisc(logoUrl, HEAD_LOGO, image = HERO_LOGO)
        Column(Modifier.weight(1f)) {
            BasicText(name, style = Sideline.type.title.copy(color = Sideline.colors.ink), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Box(Modifier.padding(top = 6.dp)) { BroadcastsStatus(page) }
        }
    }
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

/** The status line for today's [broadcasts]. A pregame is listed under "later", as its game is, yet its broadcast is on the air. */
internal fun statusOf(broadcasts: ByStatus): StatusText = when {
    broadcasts.onAir.isNotEmpty() -> StatusText("On air now", live = true)
    broadcasts.later.any { row -> row.status is BroadcastStatus.Pregame } -> StatusText("Pregame on air", live = true)
    broadcasts.later.isNotEmpty() -> StatusText("On air later today", live = false)
    broadcasts.finished.isNotEmpty() -> StatusText("Nothing more on air today", live = false)
    else -> StatusText("Nothing on air today", live = false)
}
