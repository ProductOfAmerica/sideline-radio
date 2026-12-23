@file:OptIn(UnstableApi::class)

package app.sideline.radio.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.app.ServiceCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import app.sideline.radio.AppGraph
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.Host
import app.sideline.radio.openPlayerIntent
import app.sideline.radio.platform.R
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * How far the player steps back and forward, the same both ways: for [PlayerConnection]'s buttons and a controller's (the
 * lock screen, the notification, a headset, a car).
 */
internal val SEEK_BACK: Duration = 10.seconds
internal val SEEK_FORWARD: Duration = 10.seconds

// setAudioAttributes' handleAudioFocus argument, named here since a Java method takes no named arguments.
private const val HANDLE_AUDIO_FOCUS = true

// Under a navigation prompt ExoPlayer pauses speech and ducks music (Media3
// AudioFocusManager.willPauseWhenDucked). A live broadcast is music: paused, it would
// fall further behind live at every prompt.
private val LIVE_AUDIO: AudioAttributes = AudioAttributes.Builder()
    .setUsage(C.USAGE_MEDIA)
    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
    .build()

/** Podcasts and replays: paused for the prompt, and resumed after it. */
private val ON_DEMAND_AUDIO: AudioAttributes = AudioAttributes.Builder()
    .setUsage(C.USAGE_MEDIA)
    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
    .build()

// Built per run of this service, with its own Context and player, which the application cannot supply.
@Suppress("ConstructionOutsideRoot")
class PlaybackService : MediaLibraryService() {

    private var running: Running? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val graph: AppGraph get() = application as AppGraph
    private val library by lazy { Library(graph.contentApi, graph.core, listeningHistory.entries, graph.artworkAddresses, graph.clock) }
    private val listeningHistory get() = graph.listeningHistory
    private val search by lazy { VoiceSearch(graph.contentApi, library, graph.clock) }
    private val starts by lazy { SessionStarts(graph.core, library, search, listeningHistory, graph.artworkAddresses, graph.clock) }

    /** Whether the service holds the foreground for a play button, with nothing loaded yet ([holdForeground]). */
    private var holding = false

    private val resumptions = Resumptions()

    override fun onCreate() {
        super.onCreate()
        graph.core.post(CoreEvent.Attached(Host.Playback))
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_stat_sideline) },
        )
        val board = ReconnectBoard(this, graph.core.state, graph.clock)
        val player = buildPlayer(board)
        // Built below: the session's player needs the reconnector, which reports through the session.
        lateinit var session: MediaLibrarySession
        val listening = attachListeners(player, board) { session }
        val sessionPlayer = SessionPlayer(player, listening.reconnector, graph.core.state, speedChosen = ::keepSpeed)
        session = buildSession(sessionPlayer)
        player.addListener(SkipButtons(session, graph.core.state))
        val game = PlayingGame(graph.core, graph.clock, scope)
        player.addListener(game)
        scope.launch { graph.core.state.showScores(sessionPlayer, graph.clock) }
        scope.launch { graph.core.state.showTrouble(sessionPlayer) }
        player.addAnalyticsListener(game.loads)
        val sleepTimer = SleepTimerRunner(player, graph.core.state, graph.clock, scope, graph.core::post)
        player.addListener(sleepTimer)
        val picture = CardPicture(player, graph.covers, graph.artworkAddresses, scope)
        player.addListener(picture)
        val car = CarScreen(this, scope, picture::carChanged)
        // One UI keeps the media session's title, which is the score, in a status bar chip of its own.
        val pin = if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) null else ScorePin(this, graph.core.state, scope)
        running = Running(session, listening.reconnector, listening.history, game, listening.report, sleepTimer, car, pin)
        // Android starts this service again by itself after ending it, with no caller that would be given the session. A play
        // button then reaches the session alone, and what it started played with no notification, outside the foreground.
        addSession(session)

        setListener(object : Listener {
            // Audio without a foreground service can be cut off at any moment. Pausing keeps the
            // notification truthful, and its play button is a user action that may start one.
            override fun onForegroundServiceStartNotAllowedException() {
                player.pause()
            }
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nothingLoaded = running?.session?.player?.mediaItemCount == 0
        // Looking up what to resume can take longer than Android waits for a service started by a button to go to the foreground.
        if (nothingLoaded && intent?.isPlayButton() == true) holding = holdForeground()
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = running?.session

    override fun onTaskRemoved(rootIntent: Intent?) {
        running?.history?.taskRemoved()
        val keep = running?.run {
            val player = session.player
            val autoConnected = session.connectedControllers.any(session::isAutoCompanionController)
            keepOnTaskRemoved(
                autoConnected = autoConnected,
                isPlaybackOngoing = isPlaybackOngoing,
                playWhenReady = player.playWhenReady,
                playbackState = player.playbackState,
                isReconnecting = reconnector.isWaiting,
            )
        } == true
        if (!keep) pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        running?.run {
            pin?.release()
            car.release()
            sleepTimer.release()
            report.release()
            game.release()
            history.release()
            reconnector.release()
            session.player.release()
            session.release()
        }
        running = null
        scope.cancel()
        graph.core.post(CoreEvent.Detached(Host.Playback))
        super.onDestroy()
    }

    /** Ends the hold of the foreground ([holdForeground]): when a play button's resumption is [abandoned], the service ends too. */
    private fun endHold(abandoned: Boolean) {
        if (holding && abandoned) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        holding = false
    }

    private fun buildPlayer(board: ReconnectBoard): ExoPlayer {
        val mediaSources = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(OkHttpDataSource.Factory(graph.mediaClient))
            .setLoadErrorHandlingPolicy(ReconnectLoadPolicy(board))
        val player = ExoPlayer.Builder(this, FillingRenderersFactory(this))
            .setMediaSourceFactory(mediaSources)
            // Keeps the CPU and Wi-Fi awake while playing or buffering with the screen off.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setAudioAttributes(LIVE_AUDIO, HANDLE_AUDIO_FOCUS)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(SEEK_BACK.inWholeMilliseconds)
            .setSeekForwardIncrementMs(SEEK_FORWARD.inWholeMilliseconds)
            .build()
        // Some live streams carry a video rendition next to the audio. Never download it.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
            .build()
        return player
    }

    /** Adds to [player] the listeners that set how it plays and report on it, in the order they must hear it. [session] is read when the reconnector reports. */
    private fun attachListeners(player: ExoPlayer, board: ReconnectBoard, session: () -> MediaLibrarySession): Listening {
        // Switched on each change of item, never while one plays: new attributes rebuild a playing
        // audio track, which is a gap. The player releases the old item's track before these
        // attributes reach it, and builds the new one only once the new stream answers. That
        // holds for one item at a time, as the service plays: an automatic move to a queued next
        // item would arrive here with that item's audio already in the track.
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val item = mediaItem ?: return
                val wanted = if (graph.core.state.value.isLive(item)) LIVE_AUDIO else ON_DEMAND_AUDIO
                // Even unchanged attributes make the player check its audio focus again.
                if (player.audioAttributes != wanted) player.setAudioAttributes(wanted, HANDLE_AUDIO_FOCUS)
            }
        })
        val speed = PlaybackSpeed(player, graph.core.state)
        player.addListener(speed)
        // Read here, so that a service a car starts has the choice too. Storage that cannot be read leaves 1x.
        scope.launch { graph.settings.playbackSpeed.catch { failure -> if (failure !is IOException) throw failure }.collect(speed::choose) }
        val report = NowPlayingReporter(player, graph.artworkAddresses, graph.core.state, post = graph.core::post)
        player.addListener(report)
        val reconnector = Reconnector(this, player, board) { error, notOnAir ->
            val reason = error?.takeUnless { notOnAir }?.let(board::stopReason)
            report.gaveUp(GivenUp(errorAt = error?.timestampMs?.milliseconds, reason))
            if (notOnAir && error != null) {
                val current = session()
                current.sessionExtras = Bundle(current.sessionExtras).apply { putLong(EXTRA_NOT_ON_AIR_ERROR, error.timestampMs) }
                report.notOnAir(error.timestampMs.milliseconds)
            }
        }
        player.addListener(reconnector)
        player.addAnalyticsListener(mediaArrivals(board))
        scope.launch { board.troubles.trouble.collect(report::retrying) }
        val history = HistoryWriter(player, listeningHistory, graph.core.state, graph.clock)
        player.addListener(history)
        return Listening(report, reconnector, history)
    }

    /** Keeps [speed] as the listener's choice, as the player or a controller set it on a replay or an episode. */
    private fun keepSpeed(speed: Float) {
        scope.launch {
            try {
                graph.settings.setPlaybackSpeed(speed)
            } catch (_: IOException) {
                // The speed holds for this item; the next takes the one kept.
            }
        }
    }

    private fun buildSession(sessionPlayer: SessionPlayer): MediaLibrarySession {
        // MainActivity is singleTask, so the open app comes forward and no second copy stacks on it.
        val openPlayer = PendingIntent.getActivity(this, 0, openPlayerIntent(this), PendingIntent.FLAG_IMMUTABLE)
        return MediaLibrarySession.Builder(this, sessionPlayer, LibraryCallback())
            .setSessionActivity(openPlayer)
            .build()
    }

    /** The listeners [attachListeners] added to the player. */
    private data class Listening(val report: NowPlayingReporter, val reconnector: Reconnector, val history: HistoryWriter)

    /** What exists between onCreate and onDestroy. */
    private data class Running(
        val session: MediaLibrarySession,
        val reconnector: Reconnector,
        val history: HistoryWriter,
        val game: PlayingGame,
        val report: NowPlayingReporter,
        val sleepTimer: SleepTimerRunner,
        val car: CarScreen,
        val pin: ScorePin?,
    )

    /**
     * Serves the browse tree and a car's search, turns "play this id" from a car or a headset, a voice request, or a play
     * button with nothing loaded, into a stream, as a play intent from the session, and sets the sleep timer this app's
     * own controllers ask for.
     */
    private inner class LibraryCallback : MediaLibrarySession.Callback {

        // Only this app's own controllers are offered the sleep timer, and only the notification's, which the lock screen
        // reads too, is given the skips as its buttons. The rest is as the callback's default gives it.
        override fun onConnectAsync(session: MediaSession, controller: MediaSession.ControllerInfo): ListenableFuture<MediaSession.ConnectionResult> {
            val accepted = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
            if (controller.packageName == packageName) {
                accepted.setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(SET_SLEEP_TIMER).build())
            }
            if (session.isMediaNotificationController(controller)) accepted.setMediaButtonPreferences(graph.core.state.value.skipButtons(session.player.currentMediaItem))
            return Futures.immediateFuture(accepted.build())
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != SET_SLEEP_TIMER.customAction) return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            running?.sleepTimer?.set(sleepChoiceOf(args))
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(LibraryResult.ofItem(library.root, params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.answer {
            try {
                LibraryResult.ofItemList(library.children(parentId).page(page, pageSize), params)
            } catch (_: IOException) {
                LibraryResult.ofError(SessionError.ERROR_IO)
            }
        }

        // The legacy browser a car is takes the results only after it is told they are there.
        // Media3's callback answers with a Void result.
        @Suppress("ForbiddenVoid")
        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = scope.answer {
            try {
                session.notifySearchResultChanged(browser, query, search.results(query).size, params)
                LibraryResult.ofVoid(params)
            } catch (_: IOException) {
                LibraryResult.ofError(SessionError.ERROR_IO)
            }
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.answer {
            try {
                LibraryResult.ofItemList(search.results(query).page(page, pageSize), params)
            } catch (_: IOException) {
                LibraryResult.ofError(SessionError.ERROR_IO)
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = scope.answer { mediaItems.map { starts.item(it) } }

        // Where the phone, the widget and a car all start an item, so all three resume by one rule.
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.answer {
            // A voice request with no words starts where the listener was, which only the resumption itself says.
            if (mediaItems.singleOrNull()?.let(starts::isResumption) == true) return@answer starts.resume()
            val items = mediaItems.map { starts.item(it) }
            // Asked for, so it is back in Continue listening if it was removed. HistoryWriter hears a press of play, but not
            // this: another item chosen while one plays.
            items.singleOrNull()?.let { listeningHistory.putBack(it.mediaId) }
            // Only an item asked for from its own start: a controller that names a position is obeyed.
            val resumed = items.singleOrNull()?.takeIf { startIndex == C.INDEX_UNSET }?.let { starts.startOf(it) }
            if (resumed == null) {
                MediaSession.MediaItemsWithStartPosition(items, startIndex, startPositionMs)
            } else {
                MediaSession.MediaItemsWithStartPosition(items, 0, resumed.inWholeMilliseconds)
            }
        }

        // A play button with nothing loaded: a headset's, a car's or the lock screen's, after Android ended the app or the
        // phone restarted. System UI also asks, with isForPlayback false, what it would play.
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.answer {
            // Only an outside button resumes: in the app a broadcast starts by a tap on it.
            if (controller.connectionHints.getBoolean(FROM_APP_SCREEN)) throw IOException("The app's screens start nothing by themselves")
            if (!isForPlayback) return@answer starts.offered()
            // A button can reach the session with no start of the service, and on Android 12 Media3 has just taken the service
            // out of the foreground for its empty player.
            holding = holdForeground()
            var found = false
            resumptions.began()
            try {
                starts.resume().also { found = true }
            } finally {
                resumptions.ended(found, loaded = mediaSession.player.mediaItemCount > 0)?.let(::endHold)
            }
        }

        // Bug fix: Media3 keeps the item after a stop from the notification or a stop key, so the mini player hid while
        // the rows still took the broadcast as tuned in, and a tap on its row opened a stopped player.
        override fun onPlayerInteractionFinished(session: MediaSession, controllerInfo: MediaSession.ControllerInfo, playerCommands: Player.Commands) {
            if (unloadsAfter(playerCommands::contains)) session.player.clearMediaItems()
        }
    }
}

/**
 * The lookups a play button has under way. A second press while the first still looks up starts another, which wins, so
 * only the last to end says what becomes of the hold on the foreground. Main thread only.
 */
internal class Resumptions {

    private var underWay = 0

    fun began() {
        underWay++
    }

    /** One is over, having [found] something to play or not. Null while another is under way, else whether the button is abandoned: nothing found, nothing [loaded]. */
    fun ended(found: Boolean, loaded: Boolean): Boolean? = if (--underWay > 0) null else !found && !loaded
}

/**
 * Whether what one controller just did ends with nothing loaded, [used] telling which player commands it used: a
 * stop the same interaction does not prepare again, as the app's Stop (which unloads the item itself), the
 * notification's and a stop key's are. Try again stops and prepares at once, and keeps its item.
 */
internal fun unloadsAfter(used: (Int) -> Boolean): Boolean = used(Player.COMMAND_STOP) && !used(Player.COMMAND_PREPARE)

/**
 * Whether [PlaybackService] stays up when the phone's task is swiped away from Recents.
 * Swiping the app away stops phone playback; only an active Android Auto session keeps going
 * (including while buffering or waiting to reconnect, as long as the listener still wants audio).
 */
internal fun keepOnTaskRemoved(
    autoConnected: Boolean,
    isPlaybackOngoing: Boolean,
    playWhenReady: Boolean,
    playbackState: Int,
    isReconnecting: Boolean,
): Boolean = autoConnected &&
    isPlaybackOngoing &&
    playWhenReady &&
    (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING || isReconnecting)

/** Tells [board] of each part of a stream that arrives. */
private fun mediaArrivals(board: ReconnectBoard): AnalyticsListener = object : AnalyticsListener {
    override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) {
        if (mediaLoadData.dataType == C.DATA_TYPE_MEDIA) board.troubles.clear()
    }
}

/** The player's default renderers, whose audio sink also runs [SilentChannelFillProcessor]. */
private class FillingRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    // As DefaultRenderersFactory builds its sink, with the processor added.
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
        .setAudioProcessors(arrayOf(SilentChannelFillProcessor()))
        .build()
}

/** The [page]th run of [pageSize] items, as a library browser asks for them. */
private fun <T> List<T>.page(page: Int, pageSize: Int): List<T> = drop((page.toLong() * pageSize).coerceAtMost(size.toLong()).toInt()).take(pageSize)

/** Runs [block] on this scope and hands its result, or its failure, to Media3. */
private fun <T : Any> CoroutineScope.answer(block: suspend () -> T): ListenableFuture<T> {
    val future = SettableFuture.create<T>()
    launch {
        try {
            future.set(block())
        } catch (failure: IOException) {
            future.setException(failure)
        }
    }
    return future
}
