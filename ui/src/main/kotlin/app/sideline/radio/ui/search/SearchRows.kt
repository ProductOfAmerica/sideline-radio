package app.sideline.radio.ui.search

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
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
import app.sideline.radio.ui.components.ChevronRow
import app.sideline.radio.ui.components.EpisodeRow
import app.sideline.radio.ui.components.ROW_ART
import app.sideline.radio.ui.components.ResetNotice
import app.sideline.radio.ui.components.RetryLine
import app.sideline.radio.ui.components.SchoolRow
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.ShowLogo
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.teams.PauseRing
import app.sideline.radio.ui.teams.pausableRows

// Content types of Search's list items, one lane for each kind of row.
private const val LABEL = "label"
private const val FAILURE = "failure"
private const val SEARCHING = "Searching"

internal fun LazyListScope.browseRows(page: SearchPage.Browse, favoritesReset: Reset, onDismissReset: () -> Unit, actions: SearchActions) {
    // Where My teams lives.
    when (favoritesReset) {
        Reset.None -> Unit
        Reset.Unacknowledged -> item(key = "reset", contentType = "reset-notice") { ResetNotice("Your starred teams could not be read and were cleared.", onDismissReset) }
    }
    when (val loadedDirectory = page.directory) {
        Load.Loading -> message(key = "teams-loading", text = "Loading teams")

        is Load.Failed -> {
            message(key = "teams-failed", text = "Could not load teams")
            item(key = "teams-failure", contentType = FAILURE) { RetryLine(loadedDirectory.reason, actions.onRetrySchools) }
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
            episodes(titles.episodes, state.query, playingId, actions, page.today)
        }
    }
}

private fun LazyListScope.directoryRows(directory: Directory, actions: SearchActions) {
    if (directory.nationalShows.isNotEmpty()) {
        sectionLabel("National shows")
        items(directory.nationalShows, key = { "national-${it.id}" }, contentType = { "show-row" }) { show ->
            ChevronRow(show.name, onClick = { actions.onOpenSchool(show) }, lead = { ShowLogo(show.logoUrl, ROW_ART) })
        }
    }
    // Each section prefixes its keys, so a starred team leaves one section and enters the other
    // instead of moving: the list keeps its place rather than following the team to the top.
    if (directory.mine.isNotEmpty()) {
        item(key = "label-My teams", contentType = LABEL) { SectionLabel("My teams", starred = true) }
        teamGrid(directory.mine, keyPrefix = "mine", actions)
    }
    if (directory.others.isNotEmpty()) {
        item(key = "label-others", contentType = LABEL) { SectionLabel(if (directory.mine.isEmpty()) "All teams" else "Other teams") }
        items(directory.others, key = { "other-${it.id}" }, contentType = { "school-row" }) { school -> SchoolRow(school, starred = false, onStar = { actions.onStar(school) }, onClick = { actions.onOpenSchool(school) }) }
    }
    if (directory.inOrder.isEmpty()) message(key = "teams-empty", text = "No teams to show")
}

private fun LazyListScope.schools(schools: Load<List<School>>, query: String, starred: Set<String>, actions: SearchActions) {
    sectionLabel("Schools")
    when (schools) {
        Load.Loading -> message(key = "schools-loading", text = "Loading schools")
        is Load.Failed -> item(key = "schools-failure", contentType = FAILURE) { RetryLine(schools.reason, actions.onRetrySchools) }
        is Load.Loaded -> foundSchools(schools.value, query, starred, actions)
    }
}

private fun LazyListScope.foundSchools(schools: List<School>, query: String, starred: Set<String>, actions: SearchActions) {
    if (schools.isEmpty()) {
        message(key = "schools-empty", text = "No school matches “$query”")
    } else {
        items(schools, key = { "school-${it.id}" }, contentType = { "school-row" }) { school ->
            SchoolRow(school, starred = school.id in starred, onStar = { actions.onStar(school) }, onClick = { actions.onOpenSchool(school) })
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
            item(key = "games-failure", contentType = FAILURE) { RetryLine(games.reason, actions.onRetryBroadcasts) }
        }

        is Load.Loaded ->
            if (games.value.isEmpty()) {
                sectionLabel(label)
                // What the service matches: a title or the school's full name (measured 2026-12-06).
                message(key = "games-empty", text = "No game or replay has “$query” in its title or its school's name")
            } else {
                // Results reach three weeks ahead, so a start says its day.
                pausableRows(label, games.value, playingId, loadedId, actions.rows, today, actions.onPause, withDay = true)
            }
    }
}

private fun LazyListScope.episodes(episodes: Load<List<LatestEpisode>>, query: String, playingId: String?, actions: SearchActions, today: ListenerDay) {
    sectionLabel("Episodes")
    when (episodes) {
        Load.Loading -> message(key = "episodes-loading", text = SEARCHING)
        is Load.Failed -> item(key = "episodes-failure", contentType = FAILURE) { RetryLine(episodes.reason, actions.onRetryEpisodes) }
        is Load.Loaded -> foundEpisodes(episodes.value, query, playingId, actions, today)
    }
}

private fun LazyListScope.foundEpisodes(episodes: List<LatestEpisode>, query: String, playingId: String?, actions: SearchActions, today: ListenerDay) {
    if (episodes.isEmpty()) {
        message(key = "episodes-empty", text = "No episode has “$query” in its title or its school's name")
    } else {
        items(episodes, key = { "episode-${it.episode.id}" }, contentType = { "episode-row" }) { found ->
            val playing = found.episode.id == playingId
            PauseRing(playing, actions.onPause) { EpisodeRow(found.episode, found.show, onPlay = { actions.onPlayEpisode(found) }, today = today, playing = playing) }
        }
    }
}

private fun LazyListScope.sectionLabel(label: String) {
    item(key = "label-$label", contentType = LABEL) { SectionLabel(label) }
}
