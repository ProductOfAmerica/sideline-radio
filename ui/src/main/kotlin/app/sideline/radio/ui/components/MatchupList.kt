package app.sideline.radio.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.playTapped
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.playableAt
import app.sideline.radio.rules.notStartedNotice
import app.sideline.radio.ui.theme.Sideline

/**
 * A first tap on [row], from Live or a team's page, at the time and in the zone [clock] gives: plays it once its broadcast has
 * opened (pregame too), and otherwise says when it starts.
 */
fun tuneIn(row: Matchup, core: Core, notices: Notices, clock: Clock) {
    val now = clock.now()
    val playable = row.playableAt(now)
    if (playable != null) core.playTapped(playable) else notStartedNotice(row, now, clock.zone())?.let(notices::show)
}

/** [SectionLabel] with the small star the approved mockup puts before "My teams". */
@Composable
fun StarredLabel(text: String) {
    Row(Modifier.padding(start = 22.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Star, Sideline.colors.secondary, Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        BasicText(text, style = Sideline.type.label.copy(color = Sideline.colors.secondary))
    }
}
