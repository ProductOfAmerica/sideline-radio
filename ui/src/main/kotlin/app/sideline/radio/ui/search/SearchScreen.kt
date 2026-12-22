package app.sideline.radio.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.data.Reset
import app.sideline.radio.data.School
import app.sideline.radio.lists.LatestEpisode
import app.sideline.radio.lists.SearchPage
import app.sideline.radio.lists.SearchState
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalListenerActed
import app.sideline.radio.ui.components.PlayerIds
import app.sideline.radio.ui.components.PreloadImages
import app.sideline.radio.ui.components.PullToRefresh
import app.sideline.radio.ui.components.ROW_LOGO
import app.sideline.radio.ui.components.RoundIndication
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.ScreenHeader
import app.sideline.radio.ui.components.collectEachScroll
import app.sideline.radio.ui.components.countsEveryTap
import app.sideline.radio.ui.components.outline
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.settings.SettingsButton
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.flow.Flow

/** What a tap on Search does: open a school, star it, play or open a broadcast, open its game, play or pause an episode, ask again. */
data class SearchActions(
    val onOpenSchool: (School) -> Unit,
    /** A school row's star. */
    val onStar: (School) -> Unit,
    /** A broadcast row's tap. */
    val rows: RowActions,
    val onPlayEpisode: (LatestEpisode) -> Unit,
    /** A tap on the green pause ring of the replay or episode that is playing. */
    val onPause: () -> Unit,
    val onRetrySchools: () -> Unit,
    val onRetryBroadcasts: () -> Unit,
    val onRetryEpisodes: () -> Unit,
)

/** Search before typing, a directory, and with its results. No subject, so no wash. [player] says what the player has. */
@Composable
fun SearchScreen(
    state: SearchState,
    search: TextFieldState,
    asked: Flow<Unit>,
    openedAfresh: Flow<NavKey>,
    player: PlayerIds,
    favoritesReset: Reset,
    actions: SearchActions,
    onSearchKey: () -> Unit,
    onDismissReset: () -> Unit,
    onRefresh: suspend () -> Unit,
    onSettings: () -> Unit,
) {
    val padding = screenPadding()
    val direction = LocalLayoutDirection.current
    // The window does not resize for the keyboard (edge to edge), so the list's end must be able to
    // scroll above it.
    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    PreloadDirectoryLogos(state.page)
    val list = rememberLazyListState()
    val field = remember { FocusRequester() }
    FieldWhenAsked(asked, list, search, field)
    FromTheStartWhenOpened(openedAfresh, list, search)
    PullToRefresh(onRefresh, Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(
                start = padding.calculateStartPadding(direction),
                top = padding.calculateTopPadding(),
                end = padding.calculateEndPadding(direction),
                bottom = maxOf(padding.calculateBottomPadding(), keyboard),
            ),
        ) {
            item(key = "header", contentType = "header") { ScreenHeader("Search", action = { SettingsButton(onSettings) }) }
            item(key = "search", contentType = "search-field") { SearchField(search, onSearchKey, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).focusRequester(field)) }
            refreshNotice(state.lastRefresh)
            when (val page = state.page) {
                is SearchPage.Browse -> browseRows(page, favoritesReset, onDismissReset, actions)
                is SearchPage.Results -> resultsRows(page, state, player, actions)
            }
        }
    }
}

/** Past the first screen, the rest of the logos load quietly so a scroll finds them ready. */
@Composable
private fun PreloadDirectoryLogos(page: SearchPage) {
    val directory = ((page as? SearchPage.Browse)?.directory as? Load.Loaded)?.value ?: return
    val logoUrls = remember(directory) { directory.inOrder.mapNotNull { it.logoUrl } }
    PreloadImages(logoUrls, ROW_LOGO, ROW_LOGO)
}

/** At each of [asked], Search's tab tapped again (Navigator.searchAsked): the [field], in view in [list], ready to type where [search]'s text ends. */
@Composable
private fun FieldWhenAsked(asked: Flow<Unit>, list: LazyListState, search: TextFieldState, field: FocusRequester) {
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(asked) {
        asked.collectEachScroll {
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

/** At each of [openedAfresh], a link to Search's own screen (Navigator.openTab): an empty field over the top of [list]. */
@Composable
private fun FromTheStartWhenOpened(openedAfresh: Flow<NavKey>, list: LazyListState, search: TextFieldState) {
    LaunchedEffect(openedAfresh) {
        openedAfresh.collectEachScroll {
            search.clearText()
            list.scrollToItem(0)
        }
    }
}

@Composable
private fun SearchField(state: TextFieldState, onSearchKey: () -> Unit, modifier: Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = Sideline.colors
    val acted = LocalListenerActed.current
    BasicTextField(
        state = state,
        // Typing is not a press here: the soft keyboard has a window of its own. Nor does an edit made by code come by.
        inputTransformation = InputTransformation { acted() },
        // A double tap selects a word.
        modifier = modifier.fillMaxWidth().countsEveryTap(),
        textStyle = Sideline.type.body.copy(color = colors.ink),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search),
        // Schools are matched as you type; the search key asks the service at once and puts the keyboard away.
        onKeyboardAction = {
            onSearchKey()
            keyboard?.hide()
        },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(colors.ink),
        decorator = { field -> SearchFieldFrame(state, field) },
    )
}

/** The field's outline pill, kit.css's .field: the search icon, the hint while empty, [field] itself, and the clear button once there is text. */
@Composable
private fun SearchFieldFrame(state: TextFieldState, field: @Composable () -> Unit) {
    val colors = Sideline.colors
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .outline()
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Search, colors.secondary, Modifier.size(19.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
            if (state.text.isEmpty()) {
                BasicText(
                    "Search schools, games and episodes",
                    style = Sideline.type.body.copy(color = colors.secondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            field()
        }
        if (state.text.isNotEmpty()) ClearButton(state)
    }
}

@Composable
private fun ClearButton(state: TextFieldState) {
    Box(
        Modifier.size(48.dp).clickable(interactionSource = null, indication = RoundIndication, role = Role.Button, onClick = state::clearText),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Close, Sideline.colors.secondary, Modifier.size(16.dp), contentDescription = "Clear search")
    }
}
