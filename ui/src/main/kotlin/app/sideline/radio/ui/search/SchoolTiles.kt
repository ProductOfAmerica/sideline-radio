package app.sideline.radio.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.School
import app.sideline.radio.ui.components.CARD_CORNER
import app.sideline.radio.ui.components.CardIndication
import app.sideline.radio.ui.components.LogoDisc
import app.sideline.radio.ui.components.StarButton
import app.sideline.radio.ui.components.ringed
import app.sideline.radio.ui.player.contrastRatio
import app.sideline.radio.ui.theme.Sideline

private const val TILES_PER_ROW = 2
private val TILE_GAP = 8.dp
private val TILE_HEIGHT = 108.dp
private val LOGO_DISC = 40.dp

// Search's directory as tiles: each school filled with its own color, as an object on the field rather than a wash.

/** [schools] two to a row, as [starred] or not, under keys that start with [keyPrefix]. A tile opens the school; its star stars it. */
internal fun LazyListScope.schoolTiles(schools: List<School>, keyPrefix: String, starred: Boolean, actions: SearchActions) {
    val rows = schools.chunked(TILES_PER_ROW)
    items(rows, key = { "$keyPrefix-${it.first().id}" }, contentType = { "tile-row" }) { row ->
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = TILE_GAP), horizontalArrangement = Arrangement.spacedBy(TILE_GAP)) {
            for (school in row) SchoolTile(school, starred, actions, Modifier.weight(1f))
            // A last tile alone keeps its half.
            if (row.size < TILES_PER_ROW) Spacer(Modifier.weight(1f))
        }
    }
}

/**
 * The ink on a tile of [fill]: white or black, whichever the fill holds more contrast against. Black, not the
 * theme's near-black (#111111), which leaves 4.38:1 on the worst of the 174 school colors of 2026-12-12; black keeps 4.5:1 on all (TileInkTest).
 */
internal fun tileInk(fill: Color): Color = if (contrastRatio(first = Color.White, second = fill) >= contrastRatio(first = Color.Black, second = fill)) Color.White else Color.Black

/** A school's logo on a [LogoDisc], its name and its star, on its color; the panel's when the API gives none. */
@Composable
private fun SchoolTile(school: School, starred: Boolean, actions: SearchActions, modifier: Modifier) {
    val colors = Sideline.colors
    val fill = school.color?.let { Color(it.argb).copy(alpha = 1f) } ?: colors.panel
    val ink = if (school.color == null) colors.ink else tileInk(fill)
    Box(
        modifier
            .heightIn(min = TILE_HEIGHT)
            .ringed(fill, CARD_CORNER)
            .clickable(interactionSource = null, indication = CardIndication, role = Role.Button) { actions.onOpenSchool(school) },
    ) {
        Column(Modifier.padding(12.dp)) {
            LogoDisc(school.logoUrl, LOGO_DISC)
            // Two lines for every tile, so the two of a row stand as tall as each other.
            BasicText(
                school.name,
                style = Sideline.type.label.copy(color = ink),
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Box(Modifier.align(Alignment.TopEnd)) { StarButton(starred, school.name, onClick = { actions.rows.onStar(school) }, ink = ink) }
    }
}
