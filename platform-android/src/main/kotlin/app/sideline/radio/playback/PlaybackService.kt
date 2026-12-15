@file:OptIn(UnstableApi::class)

package app.sideline.radio.playback

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import app.sideline.radio.AppGraph
import app.sideline.radio.MAIN_ACTIVITY
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.Host
import app.sideline.radio.core.Picked
import app.sideline.radio.core.PlayEvent
import app.sideline.radio.core.PlayFrom
import app.sideline.radio.core.play
import app.sideline.radio.data.resumeAt
import app.sideline.radio.platform.R
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.IOException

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

class PlaybackService : MediaLibraryService() {

    private var running: Running? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val library by lazy { (application as AppGraph).let { Library(it.contentApi, it.core, it.artworkAddresses) } }
    private val listeningHistory get() = (application as AppGraph).listeningHistory

    override fun onCreate() {
        super.onCreate()
        (application as AppGraph).core.post(CoreEvent.Attached(Host.Playback))
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_stat_sideline) },
        )
        val board = ReconnectBoard(this, (application as AppGraph).core.state)
        val mediaSources = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(OkHttpDataSource.Factory((application as AppGraph).mediaClient))
            .setLoadErrorHandlingPolicy(ReconnectLoadPolicy(board))
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSources)
            // Keeps the CPU and Wi-Fi awake while playing or buffering with the screen off.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setAudioAttributes(LIVE_AUDIO, HANDLE_AUDIO_FOCUS)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(15_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        // Some live streams carry a video rendition next to the audio. Never download it.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
            .build()
        // Switched on each change of item, never while one plays: new attributes rebuild a playing
        // audio track, which is a gap. The player releases the old item's track before these
        // attributes reach it, and builds the new one only once the new stream answers. That
        // holds for one item at a time, as the service plays: an automatic move to a queued next
        // item would arrive here with that item's audio already in the track.
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val item = mediaItem ?: return
                val wanted = if ((application as AppGraph).core.state.value.isLive(item)) LIVE_AUDIO else ON_DEMAND_AUDIO
                // Even unchanged attributes make the player check its audio focus again.
                if (player.audioAttributes != wanted) player.setAudioAttributes(wanted, HANDLE_AUDIO_FOCUS)
            }
        })
        val report = (application as AppGraph).let { app -> NowPlayingReporter(player, app.artworkAddresses, app.core.state, post = app.core::post) }
        player.addListener(report)
        // Built below: the session's player needs the reconnector, which reports through the session.
        lateinit var session: MediaLibrarySession
        val reconnector = Reconnector(this, player, board) { error ->
            session.sessionExtras =
                Bundle(session.sessionExtras).apply { putLong(EXTRA_NOT_ON_AIR_ERROR, error.timestampMs) }
            report.notOnAir(error.timestampMs)
        }
        player.addListener(reconnector)
        val history = HistoryWriter(player, listeningHistory, (application as AppGraph).core.state)
        player.addListener(history)

        // The same intent a launcher sends, so the open app comes forward as it is. Anything
        // else, a package name included, stacks a second copy on top before Android 14.
        val launch = Intent.makeMainActivity(ComponentName(this, MAIN_ACTIVITY))
        val openApp = PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE)
        val sessionPlayer = SessionPlayer(player, reconnector, (application as AppGraph).core.state)
        session = MediaLibrarySession.Builder(this, sessionPlayer, LibraryCallback())
            .setSessionActivity(openApp)
            .build()
        val game = PlayingGame((application as AppGraph).core)
        player.addListener(game)
        scope.launch { (application as AppGraph).core.state.showScores(sessionPlayer) }
        player.addAnalyticsListener(game.loads)
        running = Running(session, reconnector, history, game, report)

        setListener(object : Listener {
            // Audio without a foreground service can be cut off at any moment. Pausing keeps the
            // notification truthful, and its play button is a user action that may start one.
            override fun onForegroundServiceStartNotAllowedException() {
                player.pause()
            }
        })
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
            report.release()
            game.release()
            history.release()
            reconnector.release()
            session.player.release()
            session.release()
        }
        running = null
        scope.cancel()
        (application as AppGraph).core.post(CoreEvent.Detached(Host.Playback))
        super.onDestroy()
    }

    /** What exists between onCreate and onDestroy. */
    private data class Running(
        val session: MediaLibrarySession,
        val reconnector: Reconnector,
        val history: HistoryWriter,
        val game: PlayingGame,
        val report: NowPlayingReporter,
    )

    /** Serves the browse tree, and turns "play this id" from a car or a headset into a stream, as a play intent from the session. */
    private inner class LibraryCallback : MediaLibrarySession.Callback {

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
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = answer {
            try {
                val children = library.children(parentId)
                val from = (page.toLong() * pageSize).coerceAtMost(children.size.toLong()).toInt()
                LibraryResult.ofItemList(children.drop(from).take(pageSize), params)
            } catch (_: IOException) {
                LibraryResult.ofError(SessionError.ERROR_IO)
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = answer { playable(mediaItems) }

        // Where the phone, the widget and a car all start an item, so all three resume by one rule.
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = answer {
            val items = playable(mediaItems)
            // Only an item asked for from its own start: a controller that names a position is obeyed.
            val resumed = items.singleOrNull()?.takeIf { startIndex == C.INDEX_UNSET }?.let { startOf(it) }
            if (resumed == null) {
                MediaSession.MediaItemsWithStartPosition(items, startIndex, startPositionMs)
            } else {
                MediaSession.MediaItemsWithStartPosition(items, 0, resumed)
            }
        }

        // Bug fix: Media3 keeps the item after a stop from the notification or a stop key, so the mini player hid while
        // the rows still took the broadcast as tuned in, and a tap on its row opened a stopped player.
        override fun onPlayerInteractionFinished(session: MediaSession, controllerInfo: MediaSession.ControllerInfo, playerCommands: Player.Commands) {
            if (unloadsAfter(playerCommands::contains)) session.player.clearMediaItems()
        }

        // The app's own screens send the stream URL with the item, whose play intent the core has handed on. A car
        // sends only the id.
        private suspend fun playable(mediaItems: List<MediaItem>): List<MediaItem> = mediaItems.map { item ->
            if (item.localConfiguration != null) item else picked(item.mediaId).item.toMediaItem((application as AppGraph).artworkAddresses)
        }

        /**
         * The item of [id] for a play intent from the session, which needs no screen and no controller: fetched by id, and
         * handed on by the core, its facts in the core's state before the player loads it. Fails with an IOException when
         * there is nothing to play, or a newer intent, or audio the app started, won while it was looked up.
         */
        private suspend fun picked(id: String): Picked {
            val core = (application as AppGraph).core
            val sequence = core.play(PlayFrom.Session)
            val found = try {
                library.playable(id)
            } catch (e: IOException) {
                core.post(PlayEvent.Resolved(sequence, picked = null))
                throw e
            }
            val handedOn = core.after(PlayEvent.Resolved(sequence, found)).intents.handedOn == sequence
            if (found == null || !handedOn) throw IOException(if (found == null) "Nothing to play for $id" else "A newer play intent won over $id")
            return found
        }

        /** Where [item] starts by the listening history's rule, or null for its own start. */
        private suspend fun startOf(item: MediaItem): Long? {
            // Null when the history cannot be read: the item plays from its start rather than not at all.
            @Suppress("NullForError")
            val entry = try {
                listeningHistory.entry(item.mediaId)
            } catch (_: IOException) {
                // The history could not be read: the item plays from its start rather than not at all.
                null
            }
            return resumeAt((application as AppGraph).core.state.value.isLive(item), entry)
        }

        /** Runs [block] on the main thread and hands its result, or its failure, to Media3. */
        private fun <T : Any> answer(block: suspend () -> T): ListenableFuture<T> {
            val future = SettableFuture.create<T>()
            scope.launch {
                try {
                    future.set(block())
                } catch (e: IOException) {
                    future.setException(e)
                }
            }
            return future
        }
    }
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
