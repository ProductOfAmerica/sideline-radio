package app.sideline.radio.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.School
import app.sideline.radio.ui.components.HERO_LOGO
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LogoDisc
import app.sideline.radio.ui.components.largeText
import app.sideline.radio.ui.components.refreshAction
import app.sideline.radio.ui.components.wholeWords
import app.sideline.radio.ui.theme.Sideline

private const val TEAMS_PER_ROW = 4
private val TEAM_LOGO = 60.dp
private val BADGE_SIZE = 22.dp
private val BADGE_OFFSET = 14.dp + BADGE_SIZE / 2

/** kit.css's .faves: 16 dp between its rows, 12 in from the sides, 10 under the label. Each cell carries the gap under it. */
private val GRID_ROW_GAP = 16.dp

/**
 * The listener's [schools] as kit.css's .faves draws them, four to a row: each a large logo with a small star on it and its
 * name under it, no row and no panel. A tap opens the school; there is no star to tap, as a school is unstarred on its page.
 * Keys start with [keyPrefix].
 */
internal fun LazyListScope.teamGrid(schools: List<School>, keyPrefix: String, actions: SearchActions) {
    val rows = schools.chunked(TEAMS_PER_ROW)
    items(rows, key = { "$keyPrefix-${it.first().id}" }, contentType = { "team-grid-row" }) { row ->
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp)) {
            for (school in row) TeamCell(school, actions, Modifier.weight(1f))
            // A last row short of four keeps the cells' width.
            repeat(TEAMS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** One of the listener's teams: its logo with the star badge, its name, and a tap that opens its page. */
@Composable
private fun TeamCell(school: School, actions: SearchActions, modifier: Modifier) {
    val colors = Sideline.colors
    Column(
        modifier
            .padding(bottom = GRID_ROW_GAP)
            .refreshAction()
            .clickable(role = Role.Button, onClickLabel = "open ${school.name}") { actions.onOpenSchool(school) }
            .semantics(mergeDescendants = true) { stateDescription = "In my teams" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            LogoDisc(school.logoUrl, TEAM_LOGO, image = HERO_LOGO)
            // kit.css's .fave .badge: its left edge 14 dp right of the logo's middle, so its middle 25 dp, and 3 dp up.
            Box(
                Modifier.align(Alignment.TopCenter).offset(x = BADGE_OFFSET, y = (-3).dp).size(BADGE_SIZE).background(colors.field, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Star, colors.ink, Modifier.size(13.dp))
            }
        }
        val style = Sideline.type.status.copy(color = colors.ink, textAlign = TextAlign.Center)
        BasicText(
            school.name,
            style = style,
            maxLines = if (largeText()) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
            autoSize = wholeWords(style),
        )
    }
}
