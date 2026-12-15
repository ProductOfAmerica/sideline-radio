package app.sideline.radio.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.Reset
import app.sideline.radio.data.School
import app.sideline.radio.lists.Directory
import app.sideline.radio.lists.LatestEpisode
import app.sideline.radio.lists.SearchPage
import app.sideline.radio.lists.SearchState
import app.sideline.radio.lists.Titles
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.EpisodeRow
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.ListImage
import app.sideline.radio.ui.components.LogoDisc
import app.sideline.radio.ui.components.PreloadImages
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.ROW_LOGO
import app.sideline.radio.ui.components.ResetNotice
import app.sideline.radio.ui.components.RetryCard
import app.sideline.radio.ui.components.RoundIndication
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.ScreenHeader
import app.sideline.radio.ui.components.SectionLabel
import app.sideline.radio.ui.components.StarButton
import app.sideline.radio.ui.components.StarredLabel
import app.sideline.radio.ui.components.compactRows
import app.sideline.radio.ui.components.message
import app.sideline.radio.ui.components.panelRows
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.settings.SettingsButton
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

private val ROW_NAME_STYLE = Sideline.type.label.copy(color = Sideline.colors.ink)
private val FIELD_SHAPE = RoundedCornerShape(16.dp)
private val ART_SHAPE = RoundedCornerShape(7.dp)

/** What a tap on Search does: open a school, star it, play or open a broadcast, open its game, play an episode, ask again. */
data class SearchActions(
    val onOpenSchool: (School) -> Unit,
    /** A broadcast row's tap, star and details. Its star stars a school's row too. */
    val rows: RowActions,
    val onPlayEpisode: (LatestEpisode) -> Unit,
    val onRetrySchools: () -> Unit,
    val onRetryBroadcasts: () -> Unit,
    val onRetryEpisodes: () -> Unit,
)

/** Search before typing (frames 6 and 21) and with its results (frame 7). */
@Composable
fun SearchScreen(
    state: SearchState,
    search: TextFieldState,
    asked: Flow<Unit>,
    playingId: String?,
    favoritesReset: Reset,
    actions: SearchActions,
    onSearchKey: () -> Unit,
    onDismissReset: () -> Unit,
    onRefresh: suspend () -> Unit,
    onSettings: () -> Unit,
) {
    val padding = screenPadding()
    // The window does not resize for the keyboard (edge to edge), so the list's end must be able to
    // scroll above it.
    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    // Past the first screen, the rest of the logos load quietly so a scroll finds them ready.
    val directory = ((state.page as? SearchPage.Browse)?.directory as? Load.Loaded)?.value
    if (directory != null) {
        val logoUrls = remember(directory) { directory.inOrder.mapNotNull { it.logoUrl } }
        PreloadImages(logoUrls, ROW_LOGO, ROW_LOGO)
    }
    val list = rememberLazyListState()
    val field = remember { FocusRequester() }
    FieldWhenAsked(asked, list, search, field)
    PullToRefresh(onRefresh, Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = maxOf(padding.calculateBottomPadding(), keyboard)),
        ) {
            item(key = "header", contentType = "header") {
                // The header's 8 dp and these 8 put the button 16 dp from the edge, as on Live.
                ScreenHeader("Search", action = { SettingsButton(onSettings, Modifier.padding(end = 8.dp)) })
            }
            item(key = "search", contentType = "search-field") { SearchField(search, onSearchKey, Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp).focusRequester(field)) }
            refreshNotice(state.lastRefresh)
            when (val page = state.page) {
                is SearchPage.Browse -> {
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
                            item(key = "teams-failure", contentType = "failure") { RetryCard(loadedDirectory.reason, actions.onRetrySchools, Modifier.padding(start = 12.dp, end = 12.dp, top = 16.dp)) }
                        }

                        is Load.Loaded -> directoryRows(loadedDirectory.value, actions)
                    }
                }

                is SearchPage.Results -> {
                    schools(page.schools, state.query, state.starred, actions)
                    when (val titles = page.titles) {
                        Titles.TooShort -> Unit

                        is Titles.Asked -> {
                            games(titles.broadcasts, state, playingId, actions, page.today)
                            episodes(titles.episodes, state.query, actions, page.today)
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.directoryRows(directory: Directory, actions: SearchActions) {
    if (directory.nationalShows.isNotEmpty()) {
        item(key = "label-National Shows", contentType = "label") { SectionLabel("National Shows") }
        panelRows(directory.nationalShows, key = { "national-${it.id}" }, contentType = { "show-row" }) { ShowRow(it, actions.onOpenSchool) }
    }
    // Each section prefixes its keys, so a starred tile leaves one section and enters the other
    // instead of moving: the list keeps its place rather than following the tile to the top.
    if (directory.mine.isNotEmpty()) {
        item(key = "label-My teams", contentType = "label") { StarredLabel("My teams") }
        schoolTiles(directory.mine, keyPrefix = "mine", starred = true, actions)
    }
    if (directory.others.isNotEmpty()) {
        item(key = "label-others", contentType = "label") { SectionLabel(if (directory.mine.isEmpty()) "All teams" else "Other teams") }
        schoolTiles(directory.others, keyPrefix = "other", starred = false, actions)
    }
    if (directory.inOrder.isEmpty()) message(key = "teams-empty", text = "No teams to show")
}

private fun LazyListScope.schools(schools: Load<List<School>>, query: String, starred: Set<String>, actions: SearchActions) {
    item(key = "label-Schools", contentType = "label") { SectionLabel("Schools") }
    when (schools) {
        Load.Loading -> message(key = "schools-loading", text = "Loading schools")

        is Load.Failed -> item(key = "schools-failure", contentType = "failure") { RetryCard(schools.reason, actions.onRetrySchools, Modifier.padding(horizontal = 12.dp)) }

        is Load.Loaded ->
            if (schools.value.isEmpty()) {
                message(key = "schools-empty", text = "No school matches “$query”")
            } else {
                panelRows(schools.value, key = { "school-${it.id}" }, contentType = { "school-row" }) { SchoolRow(it, starred = it.id in starred, actions) }
            }
    }
}

/** The [games] found for [state]'s query, their days named from [today]. */
private fun LazyListScope.games(games: Load<List<Matchup>>, state: SearchState, playingId: String?, actions: SearchActions, today: LocalDate) {
    val label = "Games and replays"
    when (games) {
        Load.Loading -> {
            item(key = "label-$label", contentType = "label") { SectionLabel(label) }
            message(key = "games-loading", text = "Searching")
        }

        is Load.Failed -> {
            item(key = "label-$label", contentType = "label") { SectionLabel(label) }
            item(key = "games-failure", contentType = "failure") { RetryCard(games.reason, actions.onRetryBroadcasts, Modifier.padding(horizontal = 12.dp)) }
        }

        is Load.Loaded ->
            if (games.value.isEmpty()) {
                item(key = "label-$label", contentType = "label") { SectionLabel(label) }
                // What the service matches: a title or the school's full name (measured 2026-12-06).
                message(key = "games-empty", text = "No game or replay has “${state.query}” in its title or its school's name")
            } else {
                // Results reach three weeks ahead, so a start says its day.
                compactRows(label, games.value, playingId, state.starred, actions.rows, withDay = true, today = today)
            }
    }
}

private fun LazyListScope.episodes(episodes: Load<List<LatestEpisode>>, query: String, actions: SearchActions, today: LocalDate) {
    item(key = "label-Episodes", contentType = "label") { SectionLabel("Episodes") }
    when (episodes) {
        Load.Loading -> message(key = "episodes-loading", text = "Searching")

        is Load.Failed -> item(key = "episodes-failure", contentType = "failure") { RetryCard(episodes.reason, actions.onRetryEpisodes, Modifier.padding(horizontal = 12.dp)) }

        is Load.Loaded ->
            if (episodes.value.isEmpty()) {
                message(key = "episodes-empty", text = "No episode has “$query” in its title or its school's name")
            } else {
                panelRows(episodes.value, key = { "episode-${it.episode.id}" }, contentType = { "episode-row" }) { found -> EpisodeRow(found.episode, found.show, onPlay = { actions.onPlayEpisode(found) }, today = today) }
            }
    }
}

/** At each of [asked], Search's tab tapped again (Navigator.searchAsked): the [field], in view in [list], ready to type where [search]'s text ends. */
@Composable
private fun FieldWhenAsked(asked: Flow<Unit>, list: LazyListState, search: TextFieldState, field: FocusRequester) {
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(asked) {
        asked.collect {
            // An item scrolled out of view is not composed, so it could not take the focus. Back to the list's top, as the screen
            // opens: stopped at the field, the header above it would show cut under the status strip.
            if (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0) list.animateScrollToItem(0)
            search.edit { placeCursorAtEnd() }
            field.requestFocus()
            // Already focused, the keyboard put away, it gains no focus that would show it: shown as a tap on the field shows it.
            keyboardController?.show()
        }
    }
}

@Composable
private fun SearchField(state: TextFieldState, onSearchKey: () -> Unit, modifier: Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = Sideline.colors
    BasicTextField(
        state = state,
        modifier = modifier.fillMaxWidth(),
        textStyle = Sideline.type.label.copy(color = colors.ink),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search),
        // Schools are matched as you type; the search key asks the service at once and puts the keyboard away.
        onKeyboardAction = {
            onSearchKey()
            keyboard?.hide()
        },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(colors.ink),
        decorator = { field ->
            Row(
                Modifier
                    .heightIn(min = 48.dp)
                    .background(colors.panel, FIELD_SHAPE)
                    .border(1.dp, colors.hairline, FIELD_SHAPE)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Search, colors.secondary, Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                    if (state.text.isEmpty()) {
                        BasicText(
                            "Search schools, games and episodes",
                            style = Sideline.type.label.copy(color = colors.secondary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
                if (state.text.isNotEmpty()) {
                    Box(
                        Modifier.size(48.dp).clickable(interactionSource = null, indication = RoundIndication, role = Role.Button, onClick = state::clearText),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Close, colors.secondary, Modifier.size(16.dp), contentDescription = "Clear search")
                    }
                }
            }
        },
    )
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
        StarButton(starred, school.name, onClick = { actions.rows.onStar(school) })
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
