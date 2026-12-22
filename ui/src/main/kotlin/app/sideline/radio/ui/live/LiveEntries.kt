package app.sideline.radio.ui.live

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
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
import app.sideline.radio.core.restored
import app.sideline.radio.lists.toPlayable
import app.sideline.radio.playback.pause
import app.sideline.radio.rules.Load
import app.sideline.radio.ui.FirstFrameEvent
import app.sideline.radio.ui.FirstFrameGate
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.isLoadedIn
import app.sideline.radio.ui.components.perform
import app.sideline.radio.ui.components.playerIds
import app.sideline.radio.ui.components.tuneIn
import app.sideline.radio.ui.game.GameRoute
import app.sideline.radio.ui.nav.LiveRoute
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.nav.SearchRoute
import app.sideline.radio.ui.player.collectPlaying
import app.sideline.radio.ui.player.playIfStopped
import app.sideline.radio.ui.player.playingNow
import app.sideline.radio.ui.settings.SettingsRoute
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/** Live's screen. Its first frame is the one [gate] holds the launch screen for: see [holdForRows]. */
fun EntryProviderScope<NavKey>.liveEntries(app: AppGraph, navigator: Navigator, notices: Notices, gate: FirstFrameGate) {
    entry<LiveRoute> {
        val model: LiveViewModel = viewModel(factory = viewModelFactory { initializer { LiveViewModel(app.contentApi, app.core, app.clock, createSavedStateHandle()) } })
        val selected by model.state.collectAsStateWithLifecycle()
        val frame by gate.frame.collectAsStateWithLifecycle()
        val context = LocalContext.current.applicationContext
        LaunchedEffect(gate, model) {
            gate.holdForRows(keptToday = { app.core.restored().today.load !is Load.Loading }, live = model.state, load = context::inMemory)
        }
        val state = selected.heldBy(frame)
        // Lets go of the launch screen, in the frame that first has rows. See MainActivity.
        if (state.today !is Load.Loading) SideEffect { gate.post(FirstFrameEvent.ScreenShown) }
        // The rows follow the clock only while they can be seen.
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(model, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.whileShown() } }
        val player by app.core.collectPlaying(::playerIds)
        val asked = remember(navigator) { navigator.reselected.filter { tab -> tab == LiveRoute }.map { _ -> } }
        val pause: () -> Unit = app.player::pause
        val playLoaded: () -> Unit = { app.player.playIfStopped(app.core.playingNow) }
        LiveScreen(
            state = state,
            asked = asked,
            player = player,
            onDay = model::show,
            onChip = model::choose,
            rows = RowActions(app.clock, onPause = pause, onPlayLoaded = playLoaded) { row, tap ->
                tap.perform(row, app.core, notices, app.clock, openPlayer = { navigator.navigate(PlayerRoute) }, openSheet = { navigator.navigate(GameRoute(row.id)) })
            },
            // A first tap tunes in, or says when the game starts; a tap on the game already tuned plays it and opens the player.
            onListen = { row ->
                if (row.isLoadedIn(app.core.playingNow)) {
                    playLoaded()
                    navigator.navigate(PlayerRoute)
                } else {
                    tuneIn(row, app.core, notices, app.clock)
                }
            },
            onPause = pause,
            // Teams are starred on Search's own screen.
            onEdit = { navigator.navigate(SearchRoute) },
            // As on the show page: a first tap plays the episode, a tap on the one already loaded opens the player.
            onPlayEpisode = { latest ->
                if (latest.episode.id == app.core.playingNow.id) navigator.navigate(PlayerRoute) else latest.toPlayable()?.let(app.core::playTapped)
            },
            onRetry = model::retry,
            onRetryEpisodes = model::retryEpisodes,
            onRefresh = model::refresh,
            onSettings = { navigator.navigate(SettingsRoute) },
        )
    }
}
