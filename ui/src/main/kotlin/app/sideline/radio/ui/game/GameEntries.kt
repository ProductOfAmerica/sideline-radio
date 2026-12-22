package app.sideline.radio.ui.game

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.sideline.radio.AppGraph
import app.sideline.radio.core.playTapped
import app.sideline.radio.playback.pause
import app.sideline.radio.ui.components.playerIds
import app.sideline.radio.ui.follow.rememberFollowTap
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.nav.Sheet
import app.sideline.radio.ui.nav.SheetSceneStrategy
import app.sideline.radio.ui.player.collectPlaying
import app.sideline.radio.ui.player.playIfStopped
import app.sideline.radio.ui.player.playingNow
import kotlinx.serialization.Serializable

/** A game's details, opened by a tap on a row that cannot play now. Only the id: the sheet finds the row again, or loads it. */
@Serializable
data class GameRoute(val contentUid: String) : Sheet

/** The game sheet. */
fun EntryProviderScope<NavKey>.gameEntries(app: AppGraph, navigator: Navigator) {
    entry<GameRoute>(metadata = { SheetSceneStrategy.sheet(it) }) { route ->
        val model: GameViewModel = viewModel(
            factory = viewModelFactory { initializer { GameViewModel(app.contentApi, app.core, app.favorites, route.contentUid, app.clock) } },
        )
        val game by model.state.collectAsStateWithLifecycle()
        // The row follows the clock and the live score only while it can be seen.
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(model, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.whileShown() } }
        val player by app.core.collectPlaying(::playerIds)
        val links = LocalUriHandler.current
        val follow = rememberFollowTap(app.reminderStore, route.contentUid, model::follow)
        GameScreen(
            game = game,
            player = player,
            clock = app.clock,
            onStar = model::toggleStar,
            onLink = links::openUri,
            // The broadcast already loaded plays and opens the player, in this sheet's place; any other plays, and the
            // sheet goes.
            onListen = { listen ->
                if (app.core.playingNow.id == listen.playable.id) {
                    app.player.playIfStopped(app.core.playingNow)
                    navigator.navigate(PlayerRoute)
                } else {
                    app.core.playTapped(listen.playable)
                    navigator.close(route)
                }
            },
            // As Live's hero pauses.
            onPause = app.player::pause,
            followTap = follow,
            onRetry = model::retry,
        )
    }
}
