package app.sideline.radio.ui.podcasts

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.AppGraph
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.playTapped
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.toPlayable
import app.sideline.radio.playback.pause
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PageOf
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.player.collectPlaying
import app.sideline.radio.ui.player.playIfStopped
import app.sideline.radio.ui.player.playingNow
import kotlinx.serialization.Serializable

/** Every show, opened from Listen's Podcasts. */
@Serializable
data object AllShowsRoute : NavKey

/**
 * One podcast show and its episodes, on a wash of [color] until the show says its own; a route saved before it had one
 * comes back with none. Saved as an int, as it was before it was an [ArgbColor].
 */
@Serializable
data class PodcastShowRoute(val showUid: String, val color: ArgbColor? = null) : PageOf {
    override val subject: String get() = showUid
}

fun EntryProviderScope<NavKey>.podcastsEntries(app: AppGraph, navigator: Navigator) {
    entry<AllShowsRoute> {
        val model: AllShowsViewModel = viewModel(factory = viewModelFactory { initializer { AllShowsViewModel(app.contentApi, app.clock, app.core.state) } })
        val state by model.state.collectAsStateWithLifecycle()
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(model, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.whileShown() } }
        LifecycleStartEffect(model) {
            model.refreshIfStale()
            onStopOrDispose {}
        }
        AllShowsScreen(
            state = state,
            // close, not goBack: a second tap while the page slides away must not go back again.
            onBack = { navigator.close(AllShowsRoute) },
            onOpen = { show -> navigator.navigate(PodcastShowRoute(show.id, show.color)) },
            onRetry = model::retry,
            onRefresh = model::refresh,
        )
    }
    entry<PodcastShowRoute> { route ->
        val model: PodcastShowViewModel = viewModel(
            factory = viewModelFactory { initializer { PodcastShowViewModel(app.contentApi, route.showUid, app.clock, app.core.state) } },
        )
        val state by model.state.collectAsStateWithLifecycle()
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(model, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.whileShown() } }
        LifecycleStartEffect(model) {
            model.refreshIfStale()
            onStopOrDispose {}
        }
        val loadedId by app.core.collectPlaying(NowPlaying::id)
        val playingId by app.core.collectPlaying(NowPlaying::pausableId)
        val playLoaded: () -> Unit = { app.player.playIfStopped(app.core.playingNow) }
        // As the game sheet opens its links: in the browser.
        val links = LocalUriHandler.current
        PodcastShowScreen(
            state = state,
            color = route.color,
            loadedId = loadedId,
            playingId = playingId,
            onBack = { navigator.close(route) },
            // A first tap plays the episode; a tap on the row of the episode already loaded opens the player.
            onPlay = { show, episode ->
                if (episode.id == loadedId) navigator.navigate(PlayerRoute) else episode.toPlayable(show)?.let(app.core::playTapped)
            },
            // The pill says Play, so the episode already loaded plays as its player opens.
            onPlayNewest = { show, episode ->
                if (episode.id == loadedId) {
                    playLoaded()
                    navigator.navigate(PlayerRoute)
                } else {
                    episode.toPlayable(show)?.let(app.core::playTapped)
                }
            },
            onPlayLoaded = playLoaded,
            // As Live's hero pauses.
            onPause = app.player::pause,
            onLink = links::openUri,
            onOlder = model::loadOlder,
            onRetry = model::retry,
            onRefresh = model::refresh,
        )
    }
}
