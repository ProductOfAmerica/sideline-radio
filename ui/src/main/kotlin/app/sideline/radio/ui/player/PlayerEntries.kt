package app.sideline.radio.ui.player

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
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
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.Picked
import app.sideline.radio.core.playTapped
import app.sideline.radio.playback.PlayerConnection
import app.sideline.radio.ui.components.LocalSchoolColors
import app.sideline.radio.ui.follow.rememberPlayerFollow
import app.sideline.radio.ui.nav.DriveRoute
import app.sideline.radio.ui.nav.Navigator
import app.sideline.radio.ui.nav.PlayerRoute
import app.sideline.radio.ui.podcasts.PodcastShowRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

internal val LocalPlayerSession = staticCompositionLocalOf<PlayerSession> { error("Provided by PlayerSurface") }

/** How often the page reads the position while it is shown. */
private val POSITION_TICK = 500.milliseconds

/** What the player's card and its route's entry share: the page's model while the route is on a stack, and the pick of what is loaded ([loadedPick]). */
@Stable
internal class PlayerSession {
    var model by mutableStateOf<PlayerViewModel?>(null)
    var pick by mutableStateOf<Picked?>(null)
}

/** The card's motion, at rest where [initial] says. Its springs run in the composition's scope, which carries the system's animation scale. */
@Composable
internal fun rememberPlayerMotion(initial: PlayerPlace): PlayerMotion {
    val scope = rememberCoroutineScope()
    return remember { PlayerMotion(scope, initial) }
}

fun EntryProviderScope<NavKey>.playerEntries(app: AppGraph, navigator: Navigator) {
    // The shell draws the player (PlayerSurface); the entry keeps the page's model while the route is on a stack.
    entry<PlayerRoute> { PlayerModel(app) }
    playerChoiceEntries(app, navigator)
}

/**
 * The player's page: [PlayerScreen] wired to the player's commands, the listener's teams and the page's model. [page] is
 * what is known about [player]'s item; [open] while the player's route is; [shown], read as it changes, while any of the
 * page shows.
 */
@Composable
internal fun PlayerPage(
    app: AppGraph,
    navigator: Navigator,
    player: NowPlaying,
    page: PlayerPageState,
    open: Boolean,
    shown: () -> Boolean,
    scroll: ScrollState,
    handles: PageHandles,
) {
    val session = LocalPlayerSession.current
    val starred by app.favorites.teams.collectAsStateWithLifecycle(emptySet())
    val scope = rememberCoroutineScope()
    val links = LocalUriHandler.current

    // The page takes taps while the card moves; this does nothing once the player is no longer open.
    val close = navigator::closePlayer
    if (open) CloseWhenUnloaded(app.core, close)

    // Every transport command can move the playhead (play after the end and retry start over).
    var commands by remember { mutableIntStateOf(0) }
    fun command(send: () -> Unit) {
        send()
        commands++
    }
    val position = rememberPosition(app.player, shown, seekable = player.duration != null, commands)
    PlayerScreen(
        player = player,
        page = page,
        scroll = scroll,
        handles = handles,
        schoolColors = LocalSchoolColors.current,
        clock = app.clock,
        position = position.value ?: Duration.ZERO,
        choices = rememberPlaybackChoices(app, navigator, position = position.value ?: Duration.ZERO, duration = player.duration),
        starred = starred,
        onStar = { school -> scope.launch { app.favorites.toggle(school.id) } },
        onClose = close,
        // Drive mode takes the player's place.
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
        onRetryShow = { session.model?.retryShow() },
        follow = rememberPlayerFollow(app.core, app.reminderStore, page.shownFor(player.id)) { session.model?.broadcast },
    )
}

/** The page's model, kept with the route's entry, for the card to read ([PlayerSession]). */
@Composable
private fun PlayerModel(app: AppGraph) {
    val session = LocalPlayerSession.current
    val model: PlayerViewModel = viewModel(
        factory = viewModelFactory { initializer { PlayerViewModel(app.contentApi, app.core.playing.map { playing -> playing.id?.let { id -> session.pick.recordId(id) } }, app.settings.liveScores, app.shownBoard, app.clock) } },
    )
    DisposableEffect(model) {
        session.model = model
        onDispose { if (session.model === model) session.model = null }
    }
}

/** Unloaded from elsewhere (the notification, the service going away): nothing is left to show, so the player closes. */
@Composable
private fun CloseWhenUnloaded(core: Core, close: () -> Unit) {
    LaunchedEffect(Unit) {
        core.playing.collect { playing -> if (playing.id == null) close() }
    }
}

/**
 * The playhead, read about twice a second while the page is [shown], resumed and the item can be seeked, and again after
 * each transport command ([commands] counts them).
 */
@Composable
private fun rememberPosition(connection: PlayerConnection, shown: () -> Boolean, seekable: Boolean, commands: Int): MutableState<Duration?> {
    // Read once at the start too, for a page composed before it is shown.
    val position = remember { mutableStateOf(connection.position) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val visible by rememberUpdatedState(shown)
    LaunchedEffect(seekable, lifecycle, commands) {
        if (!seekable) return@LaunchedEffect
        // Nothing is polled while the page is hidden.
        snapshotFlow { visible() }.collectLatest { showing -> if (showing) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { position.track(connection) } }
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
