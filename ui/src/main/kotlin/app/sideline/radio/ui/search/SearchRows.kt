package app.sideline.radio.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.Reset
import app.sideline.radio.data.School
import app.sideline.radio.lists.Directory
import app.sideline.radio.lists.LatestEpisode
import app.sideline.radio.lists.ListenerDay
import app.sideline.radio.lists.SearchPage
import app.sideline.radio.lists.SearchState
import app.sideline.radio.lists.Titles
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.EpisodeRow
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.ListImage
import app.sideline.radio.ui.components.LogoDisc
import app.sideline.radio.ui.components.ROW_LOGO
import app.sideline.radio.ui.components.ResetNotice
import app.sideline.radio.ui.components.RetryCard
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.StarButton
import app.sideline.radio.ui.components.broadcastRows
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.panelRows
import app.sideline.radio.ui.theme.Sideline

private val ROW_NAME_STYLE = Sideline.type.label.copy(color = Sideline.colors.ink)
private val ART_SHAPE = RoundedCornerShape(7.dp)

// Content types of Search's list items, one lane for each kind of row.
private const val LABEL = "label"
private const val FAILURE = "failure"
private const val SEARCHING = "Searching"

internal fun LazyListScope.browseRows(page: SearchPage.Browse, favoritesReset: Reset, onDismissReset: () -> Unit, actions: SearchActions) {
    // Where My teams lives, as frame 21 draws it.
    when (favoritesReset) {
        Reset.None -> Unit

        Reset.Unacknowledged -> item(key = "reset", contentType = "reset-notice") {
            // The notice leaves the gap below it; the field above leaves none.
            Box(Modifier.padding(top = 12.dp)) { ResetNotice("Your starred teams could not be read and were cleared.", onDismissReset) }
        }
    }
    when (val loadedDirectory = page.directory) {
        Load.Loading -> message(key = "teams-loading", text = "Loading teams")

        is Load.Failed -> {
            message(key = "teams-failed", text = "Could not load teams")
            item(key = "teams-failure", contentType = FAILURE) { RetryCard(loadedDirectory.reason, actions.onRetrySchools, Modifier.padding(start = 12.dp, end = 12.dp, top = 16.dp)) }
        }

        is Load.Loaded -> directoryRows(loadedDirectory.value, actions)
    }
}

internal fun LazyListScope.resultsRows(page: SearchPage.Results, state: SearchState, playingId: String?, loadedId: String?, actions: SearchActions) {
    schools(page.schools, state.query, state.starred, actions)
    when (val titles = page.titles) {
        Titles.TooShort -> Unit

        is Titles.Asked -> {
            games(titles.broadcasts, state.query, playingId, loadedId, actions, page.today)
            episodes(titles.episodes, state.query, actions, page.today)
        }
    }
}

private fun LazyListScope.directoryRows(directory: Directory, actions: SearchActions) {
    if (directory.nationalShows.isNotEmpty()) {
        sectionLabel("National Shows")
        panelRows(directory.nationalShows, key = { "national-${it.id}" }, contentType = { "show-row" }) { ShowRow(it, actions.onOpenSchool) }
    }
    // Each section prefixes its keys, so a starred tile leaves one section and enters the other
    // instead of moving: the list keeps its place rather than following the tile to the top.
    if (directory.mine.isNotEmpty()) {
        item(key = "label-My teams", contentType = LABEL) { SectionLabel("My teams", starred = true) }
        schoolTiles(directory.mine, keyPrefix = "mine", starred = true, actions)
    }
    if (directory.others.isNotEmpty()) {
        item(key = "label-others", contentType = LABEL) { SectionLabel(if (directory.mine.isEmpty()) "All teams" else "Other teams") }
        schoolTiles(directory.others, keyPrefix = "other", starred = false, actions)
    }
    if (directory.inOrder.isEmpty()) message(key = "teams-empty", text = "No teams to show")
}

private fun LazyListScope.schools(schools: Load<List<School>>, query: String, starred: Set<String>, actions: SearchActions) {
    sectionLabel("Schools")
    when (schools) {
        Load.Loading -> message(key = "schools-loading", text = "Loading schools")

        is Load.Failed -> item(key = "schools-failure", contentType = FAILURE) { RetryCard(schools.reason, actions.onRetrySchools, Modifier.padding(horizontal = 12.dp)) }

        is Load.Loaded ->
            if (schools.value.isEmpty()) {
                message(key = "schools-empty", text = "No school matches “$query”")
            } else {
                panelRows(schools.value, key = { "school-${it.id}" }, contentType = { "school-row" }) { SchoolRow(it, starred = it.id in starred, actions) }
            }
    }
}

/** The [games] found for [query], their days named from [today]. */
// Besides its own results, it takes what the rows share: what plays, what is loaded, the actions, the day.
@Suppress("LongParameterList")
private fun LazyListScope.games(games: Load<List<Matchup>>, query: String, playingId: String?, loadedId: String?, actions: SearchActions, today: ListenerDay) {
    val label = "Games and replays"
    when (games) {
        Load.Loading -> {
            sectionLabel(label)
            message(key = "games-loading", text = SEARCHING)
        }

        is Load.Failed -> {
            sectionLabel(label)
            item(key = "games-failure", contentType = FAILURE) { RetryCard(games.reason, actions.onRetryBroadcasts, Modifier.padding(horizontal = 12.dp)) }
        }

        is Load.Loaded ->
            if (games.value.isEmpty()) {
                sectionLabel(label)
                // What the service matches: a title or the school's full name (measured 2026-12-06).
                message(key = "games-empty", text = "No game or replay has “$query” in its title or its school's name")
            } else {
                // Results reach three weeks ahead, so a start says its day.
                broadcastRows(label, games.value, playingId, loadedId, actions.rows, today, withDay = true)
            }
    }
}

private fun LazyListScope.episodes(episodes: Load<List<LatestEpisode>>, query: String, actions: SearchActions, today: ListenerDay) {
    sectionLabel("Episodes")
    when (episodes) {
        Load.Loading -> message(key = "episodes-loading", text = SEARCHING)

        is Load.Failed -> item(key = "episodes-failure", contentType = FAILURE) { RetryCard(episodes.reason, actions.onRetryEpisodes, Modifier.padding(horizontal = 12.dp)) }

        is Load.Loaded ->
            if (episodes.value.isEmpty()) {
                message(key = "episodes-empty", text = "No episode has “$query” in its title or its school's name")
            } else {
                panelRows(episodes.value, key = { "episode-${it.episode.id}" }, contentType = { "episode-row" }) { found -> EpisodeRow(found.episode, found.show, onPlay = { actions.onPlayEpisode(found) }, today = today) }
            }
    }
}

private fun LazyListScope.sectionLabel(label: String) {
    item(key = "label-$label", contentType = LABEL) { SectionLabel(label) }
}

/** A school: its logo on a round badge, as a broadcast row draws one, its name, and its star. A tap opens its page. */
@Composable
private fun SchoolRow(school: School, starred: Boolean, actions: SearchActions) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { actions.onOpenSchool(school) }.padding(start = 12.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LogoDisc(school.logoUrl, 24.dp)
        BasicText(
            school.name,
            style = ROW_NAME_STYLE,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 10.dp, end = 4.dp),
        )
        StarButton(starred, school.name, onClick = { actions.onStar(school) })
    }
}

/** A national show: its logo on a rounded square, as a broadcaster's art is drawn, its name, and a chevron. A tap opens its page. */
@Composable
private fun ShowRow(show: School, onOpen: (School) -> Unit) {
    val colors = Sideline.colors
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(show) }.padding(start = 11.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).background(colors.inner, ART_SHAPE).border(1.dp, colors.hairline, ART_SHAPE), contentAlignment = Alignment.Center) {
            // Inset enough that its corners stay inside the rounded ones.
            ListImage(show.logoUrl, ROW_LOGO, ROW_LOGO, Modifier.size(ROW_LOGO))
        }
        BasicText(
            show.name,
            style = ROW_NAME_STYLE,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 10.dp, end = 4.dp),
        )
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(Icons.ChevronRight, colors.ink, Modifier.size(18.dp)) }
    }
}
