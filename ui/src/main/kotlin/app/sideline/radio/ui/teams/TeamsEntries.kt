package app.sideline.radio.ui.teams

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalUriHandler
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
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.playback.pause
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.components.RowActions
import app.sideline.radio.ui.components.isLoadedIn
import app.sideline.radio.ui.components.perform
import app.sideline.radio.ui.components.playerIds
import app.sideline.radio.ui.components.tuneIn
import app.sideline.radio.ui.game.GameRoute
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PageOf
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.player.collectPlaying
import app.sideline.radio.ui.player.playIfStopped
import app.sideline.radio.ui.player.playingNow
import kotlinx.serialization.Serializable

/**
 * One school's page, or a national show's. Opened from Search, which already has the name, logo and color
 * (the page's wash) to show. A route saved before it had a color comes back with none; its color is saved as an int,
 * as it was before it was an [ArgbColor].
 */
@Serializable
data class TeamRoute(val sourceUid: String, val name: String, val logoUrl: String?, val color: ArgbColor? = null) : PageOf {
    override val subject: String get() = sourceUid
}

fun EntryProviderScope<NavKey>.teamsEntries(app: AppGraph, navigator: Navigator, notices: Notices) {
    entry<TeamRoute> { route ->
        val model: TeamViewModel = viewModel(
            factory = viewModelFactory { initializer { TeamViewModel(app.contentApi, app.core, app.favorites, route.sourceUid, app.clock, createSavedStateHandle()) } },
        )
        val page by model.state.collectAsStateWithLifecycle()
        // The rows follow the clock and the live scores only while they can be seen.
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(model, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.whileShown() } }
        val player by app.core.collectPlaying(::playerIds)
        val pause: () -> Unit = app.player::pause
        val playLoaded: () -> Unit = { app.player.playIfStopped(app.core.playingNow) }
        val links = LocalUriHandler.current
        TeamScreen(
            name = route.name,
            logoUrl = route.logoUrl,
            color = route.color,
            page = page,
            player = player,
            // As on Live: what can play now plays, or opens the player when it is the one loaded; any other row opens its sheet.
            rows = RowActions(app.clock, onPause = pause, onPlayLoaded = playLoaded) { row, tap ->
                tap.perform(row, app.core, notices, app.clock, openPlayer = { navigator.navigate(PlayerRoute) }, openSheet = { navigator.navigate(GameRoute(row.id)) })
            },
            // As Live's hero: a first tap tunes in, or says when the broadcast starts; a tap on the one already tuned plays it and opens the player.
            onListen = { row ->
                if (row.isLoadedIn(app.core.playingNow)) {
                    playLoaded()
                    navigator.navigate(PlayerRoute)
                } else {
                    tuneIn(row, app.core, notices, app.clock)
                }
            },
            onPause = pause,
            // close, not goBack: a second tap while the page slides away must not go back again.
            onBack = { navigator.close(route) },
            onStar = model::toggleStar,
            // As the game sheet opens its links.
            onWebsite = links::openUri,
            onChip = model::choose,
            onRetry = model::retry,
            onRefresh = model::refresh,
        )
    }
}
