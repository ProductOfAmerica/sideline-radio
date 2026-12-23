package app.sideline.radio.ui.listen

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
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
import app.sideline.radio.lists.toPlayable
import app.sideline.radio.playback.pause
import app.sideline.radio.ui.components.NoticeAction
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.perform
import app.sideline.radio.ui.components.playerIds
import app.sideline.radio.ui.game.GameRoute
import app.sideline.radio.ui.nav.ListenRoute
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.player.collectPlaying
import app.sideline.radio.ui.player.playIfStopped
import app.sideline.radio.ui.player.playingNow
import app.sideline.radio.ui.podcasts.AllShowsRoute
import app.sideline.radio.ui.settings.SettingsRoute
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

fun EntryProviderScope<NavKey>.listenEntries(app: AppGraph, navigator: Navigator, notices: Notices) {
    entry<ListenRoute> {
        val model: ListenViewModel = viewModel(factory = viewModelFactory { initializer { ListenViewModel(app.contentApi, app.favorites.teams, app.settings.liveScores, app.clock, createSavedStateHandle(), app.core.state) } })
        val state by model.state.collectAsStateWithLifecycle()
        LifecycleStartEffect(model) {
            model.refreshIfStale()
            onStopOrDispose {}
        }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(model, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.whileShown() } }
        val continueModel: ContinueListeningViewModel = viewModel(
            factory = viewModelFactory { initializer { ContinueListeningViewModel(app.listeningHistory, app.contentApi, app.core, app.clock) } },
        )
        val continueCard by continueModel.state.collectAsStateWithLifecycle()
        val player by app.core.collectPlaying(::playerIds)
        val asked = remember(navigator) { navigator.reselected.filter { tab -> tab == ListenRoute }.map { _ -> } }
        val pause: () -> Unit = app.player::pause
        val playLoaded: () -> Unit = { app.player.playIfStopped(app.core.playingNow) }
        ListenScreen(
            state = state,
            asked = asked,
            continueCard = continueCard,
            player = player,
            actions = ListenActions(
                onList = model::show,
                onChip = model::choose,
                // As on Live: a first tap plays the replay, a tap on the one already loaded opens the player.
                rows = RowActions(app.clock, onPause = pause, onPlayLoaded = playLoaded) { row, tap ->
                    tap.perform(row, app.core, notices, app.clock, openPlayer = { navigator.navigate(PlayerRoute) }, openSheet = { navigator.navigate(GameRoute(row.id)) })
                },
                // A first tap fetches the item again and plays it where the listener stopped; a tap on the one already loaded opens the player.
                onResume = { entry -> if (entry.id == app.core.playingNow.id) navigator.navigate(PlayerRoute) else continueModel.open(entry) },
                onEditContinue = continueModel::edit,
                onRemove = { entry ->
                    continueModel.remove(entry)
                    notices.show("Removed from Continue listening", NoticeAction("Undo") { continueModel.putBack(entry) })
                },
                onPause = pause,
                onDismissReset = continueModel::acknowledgeReset,
                onOlder = model::loadOlder,
                // As on the show page: a first tap plays the episode, a tap on the one already loaded opens the player.
                onPlayEpisode = { latest ->
                    if (latest.episode.id == app.core.playingNow.id) navigator.navigate(PlayerRoute) else latest.toPlayable()?.let(app.core::playTapped)
                },
                onAllShows = { navigator.navigate(AllShowsRoute) },
                onRetry = model::retry,
                onRefresh = model::refresh,
                onSettings = { navigator.navigate(SettingsRoute) },
            ),
        )
    }
}
