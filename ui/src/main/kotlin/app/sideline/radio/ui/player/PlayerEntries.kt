package app.sideline.radio.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import app.sideline.radio.core.Core
import app.sideline.radio.core.playTapped
import app.sideline.radio.playback.PlayerConnection
import app.sideline.radio.ui.components.LocalSchoolColors
import app.sideline.radio.ui.components.SheetHeight
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.nav.SheetSceneStrategy
import app.sideline.radio.ui.podcasts.PodcastShowRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** How often the page reads the position while it is shown. */
private val POSITION_TICK = 500.milliseconds

fun EntryProviderScope<NavKey>.playerEntries(app: AppGraph, navigator: Navigator) {
    entry<PlayerRoute>(metadata = SheetSceneStrategy.sheet(PlayerRoute, SheetHeight.Full)) {
        PlayerPage(app, navigator)
    }
}

/** The player sheet: [PlayerScreen] wired to what the core says is playing, the player's commands, the listener's teams and the page's own record. */
@Composable
private fun PlayerPage(app: AppGraph, navigator: Navigator) {
    var pick by remember { mutableStateOf(app.core.state.value.loadedPick(null)) }
    var pickedPage by remember { mutableStateOf(app.core.state.value.pickedPage(pick)) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            app.core.state.collect { state ->
                pick = state.loadedPick(pick)
                if (state.playing.item != null) pickedPage = state.pickedPage(pick)
            }
        }
    }
    val model: PlayerViewModel = viewModel(
        factory = viewModelFactory { initializer { PlayerViewModel(app.contentApi, app.core.playing.map { playing -> playing.id?.let { pick.recordId(it) } }, app.settings.liveScores, app.shownBoard, app.clock) } },
    )
    val record by model.state.collectAsStateWithLifecycle()
    // Stop unloads the item while the sheet is still sliding away: keep drawing the item it showed.
    val player by remember { app.core.playing.filter { playing -> playing.id != null } }
        .collectAsStateWithLifecycle(initialValue = app.core.playingNow)
    val starred by app.favorites.teams.collectAsStateWithLifecycle(emptySet())
    val scope = rememberCoroutineScope()
    val links = LocalUriHandler.current

    // The sheet takes taps while it slides away; close() does nothing once it is no longer on top.
    val close = { navigator.close(PlayerRoute) }
    CloseWhenUnloaded(app.core, close)

    // Every transport command can move the playhead (play after the end and retry start over).
    var commands by remember { mutableIntStateOf(0) }
    fun command(send: () -> Unit) {
        send()
        commands++
    }
    val position = rememberPosition(app.player, seekable = player.duration != null, commands)
    PlayerScreen(
        player = player,
        page = record.orPicked(player.id, pickedPage, namedTeams(pick, player)),
        schoolColors = LocalSchoolColors.current,
        clock = app.clock,
        position = position.value ?: Duration.ZERO,
        starred = starred,
        onStar = { school -> scope.launch { app.favorites.toggle(school.id) } },
        onClose = close,
        // Drive mode takes the sheet's place.
        onDrive = { navigator.navigate(DriveRoute) },
        onStop = {
            app.player.stop()
            close()
        },
        onPlayPause = { command { app.player.togglePlayPause(player.status) } },
        onRetry = { command(app.player::retry) },
        onSeekBack = { command(app.player::seekBack) },
        onSeekForward = { command(app.player::seekForward) },
        onSeek = { target ->
            // Until the read after the seek: the thumb stays where the finger left it.
            position.value = target
            command { app.player.seekTo(target) }
        },
        onGoToLive = { command(app.player::goToLive) },
        // Another crew is an ordinary change of item for the service.
        onPlayCrew = app.core::playTapped,
        onLink = links::openUri,
        onShow = { showId -> navigator.navigate(PodcastShowRoute(showId)) },
        onRetryShow = model::retryShow,
    )
}

/** Unloaded from elsewhere (the notification, the service going away): nothing is left to show, so the sheet closes. */
@Composable
private fun CloseWhenUnloaded(core: Core, close: () -> Unit) {
    LaunchedEffect(Unit) {
        core.playing.collect { playing -> if (playing.id == null) close() }
    }
}

/**
 * The playhead, read about twice a second while the page is resumed and the item can be seeked,
 * and again after each transport command ([commands] counts them).
 */
@Composable
private fun rememberPosition(connection: PlayerConnection, seekable: Boolean, commands: Int): MutableState<Duration?> {
    // Read once at the start too: the page only resumes after its opening transition has settled.
    val position = remember { mutableStateOf(connection.position) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(seekable, lifecycle, commands) {
        if (!seekable) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { position.track(connection) }
    }
    return position
}

/** Holds [connection]'s playhead, read every [POSITION_TICK] until cancelled. */
private suspend fun MutableState<Duration?>.track(connection: PlayerConnection) {
    while (true) {
        // Commands are posted to the main thread; a frame later the controller has the new position.
        withFrameNanos {}
        value = connection.position
        delay(POSITION_TICK)
    }
}
