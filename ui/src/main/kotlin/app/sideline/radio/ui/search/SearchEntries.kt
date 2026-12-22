package app.sideline.radio.ui.search

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.AppGraph
import app.sideline.radio.core.playTapped
import app.sideline.radio.data.Reset
import app.sideline.radio.lists.toPlayable
import app.sideline.radio.playback.pause
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.perform
import app.sideline.radio.ui.components.playerIds
import app.sideline.radio.ui.game.GameRoute
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.nav.SearchRoute
import app.sideline.radio.ui.player.collectPlaying
import app.sideline.radio.ui.player.playIfStopped
import app.sideline.radio.ui.player.playingNow
import app.sideline.radio.ui.settings.SettingsRoute
import app.sideline.radio.ui.teams.TeamRoute

fun EntryProviderScope<NavKey>.searchEntries(app: AppGraph, navigator: Navigator, notices: Notices) {
    entry<SearchRoute> {
        val model: SearchViewModel = viewModel(factory = viewModelFactory { initializer { SearchViewModel(app.contentApi, app.core, app.favorites, app.clock, createSavedStateHandle()) } })
        val state by model.state.collectAsStateWithLifecycle()
        // The rows follow the clock and the live scores only while they can be seen.
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(model, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.whileShown() } }
        val favoritesReset by app.favorites.reset.collectAsStateWithLifecycle(initialValue = Reset.None)
        val player by app.core.collectPlaying(::playerIds)
        val pause: () -> Unit = app.player::pause
        val playLoaded: () -> Unit = { app.player.playIfStopped(app.core.playingNow) }
        SearchScreen(
            state = state,
            search = model.search,
            asked = navigator.searchAsked,
            openedAfresh = navigator.openedAfresh,
            player = player,
            favoritesReset = favoritesReset,
            actions = SearchActions(
                onOpenSchool = { school -> navigator.navigate(TeamRoute(sourceUid = school.id, name = school.name, logoUrl = school.logoUrl, color = school.color)) },
                onStar = model::toggleStar,
                // As on Live: what can play now plays, or opens the player when it is the one loaded; any other row opens its sheet.
                rows = RowActions(app.clock, onPause = pause, onPlayLoaded = playLoaded) { row, tap ->
                    tap.perform(row, app.core, notices, app.clock, openPlayer = { navigator.navigate(PlayerRoute) }, openSheet = { navigator.navigate(GameRoute(row.id)) })
                },
                // As Live's latest episodes: a first tap plays the episode, a tap on the one already loaded opens the player.
                onPlayEpisode = { result ->
                    if (result.episode.id == app.core.playingNow.id) navigator.navigate(PlayerRoute) else result.toPlayable()?.let(app.core::playTapped)
                },
                onPause = pause,
                onRetrySchools = model::retrySchools,
                onRetryBroadcasts = model::retryBroadcasts,
                onRetryEpisodes = model::retryEpisodes,
            ),
            onSearchKey = model::searchNow,
            onDismissReset = model::acknowledgeReset,
            onRefresh = model::refresh,
            onSettings = { navigator.navigate(SettingsRoute) },
        )
    }
}
