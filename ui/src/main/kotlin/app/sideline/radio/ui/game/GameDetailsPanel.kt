package app.sideline.radio.ui.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.GameDetails
import app.sideline.radio.data.Site
import app.sideline.radio.ui.components.CardShape
import app.sideline.radio.ui.components.Hairline
import app.sideline.radio.ui.components.LabeledLink
import app.sideline.radio.ui.components.LinkButtons
import app.sideline.radio.ui.theme.Sideline

/** Whether [Details] has at least one row or link to render. */
internal fun GameDetails.hasShownDetails(withEvent: Boolean): Boolean = (withEvent && tournament != null) ||
    site != null ||
    city != null ||
    venue != null ||
    tv != null ||
    boxScoreUrl != null ||
    liveStatsUrl != null ||
    watchUrl != null

@Composable
internal fun Panel(modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().clip(CardShape).background(Sideline.colors.panel)) { content() }
}

/**
 * Only what the API gives: where, the channel, and the links, which open in the browser, as spec frames
 * 9, 10, 12 and 13 draw them. The player shows it too, with the tournament first as [withEvent] asks
 * (frames 9 and 10); this sheet names the tournament under its title instead (frame 12).
 */
@Composable
internal fun Details(
    game: GameDetails,
    onLink: (String) -> Unit,
    modifier: Modifier = Modifier,
    withEvent: Boolean = false,
    heading: String? = null,
) {
    val rows = game.detailRows(withEvent)
    val links = listOfNotNull(
        // First once it is posted, the game being over (frames 9 and 10).
        game.boxScoreUrl?.let { url -> LabeledLink(label = "Box score", url = url) },
        game.liveStatsUrl?.let { url -> LabeledLink(label = "Live stats", url = url) },
        game.watchUrl?.let { url -> LabeledLink(label = "Watch", url = url) },
    )
    if (rows.isEmpty() && links.isEmpty()) return
    Panel(modifier) {
        if (heading != null) DetailsHeading(heading, game.summary(withEvent))
        DetailRows(rows)
        if (links.isNotEmpty()) {
            if (rows.isNotEmpty()) Hairline()
            LinkButtons(links, onLink, Modifier.padding(8.dp))
        }
    }
}

/** The one line under the heading: the tournament when [withEvent] asks for it, the city, the venue and the channel. */
private fun GameDetails.summary(withEvent: Boolean): String? = listOfNotNull(
    tournament?.takeIf { withEvent },
    city,
    venue,
    tv,
).takeIf { it.isNotEmpty() }?.joinToString(" · ")

@Composable
private fun DetailsHeading(heading: String, summary: String?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp)) {
        BasicText(
            heading,
            style = Sideline.type.status.copy(color = Sideline.colors.ink),
            modifier = Modifier.semantics { heading() },
        )
        summary?.let {
            BasicText(
                it,
                style = Sideline.type.caption.copy(color = Sideline.colors.secondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
    Hairline()
}

@Composable
private fun DetailRows(rows: List<DetailRow>) {
    rows.forEachIndexed { index, (label, value) ->
        if (index > 0) Hairline()
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp)) {
            BasicText(label, style = Sideline.type.small.copy(color = Sideline.colors.secondary))
            BasicText(
                value,
                style = Sideline.type.small.copy(color = Sideline.colors.ink, textAlign = TextAlign.End),
                modifier = Modifier.weight(1f).padding(start = 12.dp),
            )
        }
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
