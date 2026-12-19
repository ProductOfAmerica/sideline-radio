package app.sideline.radio.ui.game

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.GameDetails
import app.sideline.radio.data.Site
import app.sideline.radio.ui.components.KeyValueRow
import app.sideline.radio.ui.components.LabeledLink
import app.sideline.radio.ui.components.LinkButtons
import app.sideline.radio.ui.components.SectionLabel

/** Whether [Details] has at least one row or link to render. */
internal fun GameDetails.hasShownDetails(withEvent: Boolean): Boolean = (withEvent && tournament != null) ||
    site != null ||
    city != null ||
    venue != null ||
    tv != null ||
    boxScoreUrl != null ||
    liveStatsUrl != null ||
    watchUrl != null

/**
 * Only what the API gives, flat on its screen: where, the channel, and the links, which open in the browser, under
 * a [heading] label. The player shows it too, with the tournament first as [withEvent] asks; the game sheet names the
 * tournament under its hero instead.
 */
@Composable
internal fun Details(
    game: GameDetails,
    onLink: (String) -> Unit,
    modifier: Modifier = Modifier,
    withEvent: Boolean = false,
    heading: String = "Details",
) {
    val rows = game.detailRows(withEvent)
    val links = listOfNotNull(
        // First once it is posted, the game being over.
        game.boxScoreUrl?.let { url -> LabeledLink(label = "Box score", url = url) },
        game.liveStatsUrl?.let { url -> LabeledLink(label = "Live stats", url = url) },
        game.watchUrl?.let { url -> LabeledLink(label = "Watch", url = url) },
    )
    if (rows.isEmpty() && links.isEmpty()) return
    Column(modifier.fillMaxWidth()) {
        SectionLabel(heading)
        rows.forEachIndexed { index, (label, value) -> KeyValueRow(label, value, first = index == 0) }
        if (links.isNotEmpty()) LinkButtons(links, onLink, Modifier.padding(start = 20.dp, end = 20.dp, top = if (rows.isEmpty()) 0.dp else 14.dp))
    }
}

/** One row of [Details]: what it names and what it says. */
private data class DetailRow(val label: String, val value: String)

/** The label and value rows: the event when [withEvent] asks for it, where, and the channel. */
private fun GameDetails.detailRows(withEvent: Boolean): List<DetailRow> = listOfNotNull(
    tournament?.takeIf { withEvent }?.let { DetailRow(label = "Event", value = it) },
    site?.let {
        DetailRow(
            label = "Site",
            value = when (it) {
                Site.Home -> "Home"
                Site.Away -> "Away"
                Site.Neutral -> "Neutral site"
            },
        )
    },
    listOfNotNull(city, venue).takeIf { it.isNotEmpty() }?.let { DetailRow(label = "Location", value = it.joinToString(" · ")) },
    tv?.let { DetailRow(label = "TV", value = it) },
)
