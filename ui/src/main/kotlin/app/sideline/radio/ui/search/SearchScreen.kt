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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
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
import app.sideline.radio.ui.components.Feed
import app.sideline.radio.ui.components.FeedState
import app.sideline.radio.ui.components.Icon
import app.sideline.radio.ui.components.Icons
import app.sideline.radio.ui.components.LocalBottomChrome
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
import app.sideline.radio.ui.components.endsAboveChrome
import app.sideline.radio.ui.components.largeText
import app.sideline.radio.ui.components.outline
import app.sideline.radio.ui.components.refreshNotice
import app.sideline.radio.ui.components.rememberFeed
import app.sideline.radio.ui.components.screenPadding
import app.sideline.radio.ui.components.wideWindow
import app.sideline.radio.ui.settings.SettingsButton
import app.sideline.radio.ui.theme.Sideline
import kotlinx.coroutines.flow.Flow

/** How wide the search field grows on a wide window's title line. */
private val SEARCH_WIDEST = 440.dp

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
    // A wide window's list already ends above what floats at the bottom, which the keyboard covers.
    val wide = wideWindow()
    val covered = if (wide) keyboard - LocalBottomChrome.current else keyboard
    val contentPadding = PaddingValues(
        start = padding.calculateStartPadding(direction),
        top = padding.calculateTopPadding(),
        end = padding.calculateEndPadding(direction),
        bottom = maxOf(padding.calculateBottomPadding(), covered),
    )
    val feed = rememberFeed(contentPadding)
    val field = remember { FocusRequester() }
    FieldWhenAsked(asked, feed, search, field)
    FromTheStartWhenOpened(openedAfresh, feed, search)
    val searchField: @Composable (Modifier) -> Unit = { modifier -> SearchField(search, onSearchKey, modifier.focusRequester(field)) }
    PullToRefresh(onRefresh, Modifier.fillMaxSize()) {
        Feed(feed, Modifier.fillMaxSize().endsAboveChrome(), contentPadding) {
            item(key = "header", contentType = "header") {
                ScreenHeader("Search", action = { SettingsButton(onSettings) }, besideWidest = SEARCH_WIDEST, beside = if (wide) ({ searchField(Modifier) }) else null)
            }
            // Empty in a wide window, whose header's line holds it.
            item(key = "search", contentType = "search-field") { if (!wide) searchField(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) }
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

/** At each of [asked], Search's tab tapped again (Navigator.searchAsked): the [field], in view in [feed], ready to type where [search]'s text ends. */
@Composable
private fun FieldWhenAsked(asked: Flow<Unit>, feed: FeedState, search: TextFieldState, field: FocusRequester) {
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(asked, feed) {
        asked.collectEachScroll {
            // An item scrolled out of view is not composed, so it could not take the focus. Back to the list's top, as the screen
            // opens: stopped at the field, the header above it would show cut under the status strip.
            if (feed.spot.index > 0 || feed.spot.offset > 0) feed.animateScrollToTop()
            search.edit { placeCursorAtEnd() }
            field.requestFocus()
            // Already focused, the keyboard put away, it gains no focus that would show it: shown as a tap on the field shows it.
            keyboardController?.show()
        }
    }
}

/** At each of [openedAfresh], a link to Search's own screen (Navigator.openTab): an empty field over the top of [feed]. */
@Composable
private fun FromTheStartWhenOpened(openedAfresh: Flow<NavKey>, feed: FeedState, search: TextFieldState) {
    LaunchedEffect(openedAfresh, feed) {
        openedAfresh.collectEachScroll {
            search.clearText()
            feed.scrollToTop()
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
    var focused by remember { mutableStateOf(false) }
    // A keyboard's focus is ringed; a tap's shows its cursor.
    val ringed = focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .onFocusChanged { focused = it.hasFocus }
            .outline(if (ringed) colors.ink else colors.ring, width = if (ringed) 2.dp else 1.dp)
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
                    maxLines = if (largeText()) Int.MAX_VALUE else 1,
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
