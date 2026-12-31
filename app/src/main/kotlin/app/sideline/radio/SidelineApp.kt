package app.sideline.radio

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.updateAll
import app.sideline.radio.core.CatalogEvent
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.CoreWiring
import app.sideline.radio.core.NetworkReturns
import app.sideline.radio.core.PlayEvent
import app.sideline.radio.core.ReminderEvent
import app.sideline.radio.core.ReminderPorts
import app.sideline.radio.core.Reminding
import app.sideline.radio.core.ScoreEvent
import app.sideline.radio.core.Switches
import app.sideline.radio.core.UpdatePorts
import app.sideline.radio.core.Updating
import app.sideline.radio.core.WidgetEvent
import app.sideline.radio.core.audioUnderWay
import app.sideline.radio.core.remakesOldFiles
import app.sideline.radio.core.streamsOnAir
import app.sideline.radio.data.CachedFiles
import app.sideline.radio.data.Car
import app.sideline.radio.data.CrashFile
import app.sideline.radio.data.CrashKeeper
import app.sideline.radio.data.Favorites
import app.sideline.radio.data.ListeningHistory
import app.sideline.radio.data.Releases
import app.sideline.radio.data.Settings
import app.sideline.radio.data.SnapshotFile
import app.sideline.radio.data.api.ApiFreshnessInterceptor
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.SavedCopies
import app.sideline.radio.data.bluetoothOutputs
import app.sideline.radio.data.forImages
import app.sideline.radio.data.playoffs.EspnSite
import app.sideline.radio.data.playoffs.logNoAnswer
import app.sideline.radio.data.scores.FastcastTransport
import app.sideline.radio.data.scores.JavaZlibInflater
import app.sideline.radio.data.scores.logScoreStep
import app.sideline.radio.playback.ArtworkAddresses
import app.sideline.radio.playback.Covers
import app.sideline.radio.playback.PlayerConnection
import app.sideline.radio.playback.WarmConnections
import app.sideline.radio.reminders.AlarmsOnDevice
import app.sideline.radio.reminders.DailyWork
import app.sideline.radio.reminders.NoticesOnDevice
import app.sideline.radio.reminders.ReminderStore
import app.sideline.radio.rules.ShownBoard
import app.sideline.radio.ui.components.SuccessesOnly
import app.sideline.radio.ui.components.ThumbnailFetcher
import app.sideline.radio.ui.components.ThumbnailKeyer
import app.sideline.radio.ui.components.failureReason
import app.sideline.radio.updates.InstallerOnDevice
import app.sideline.radio.updates.ReleaseDownloads
import app.sideline.radio.updates.updateApk
import app.sideline.radio.widget.TonightWidget
import app.sideline.radio.widget.TonightWidgetReceiver
import app.sideline.radio.widget.WidgetUpdates
import app.sideline.radio.widget.mostRows
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.minutes

private val API_BASE_URL = "https://orange-content-api-staging.sidearmsports.com/".toHttpUrl()
private const val API_CACHE_BYTES = 16L * 1024 * 1024

/** What ESPN's own site reads its schedules from. site.api.espn.com has the same, but refuses the app on a phone (403, 2026-12-31). */
private val ESPN_BASE_URL = "https://site.web.api.espn.com/apis/site/v2/sports/".toHttpUrl()

/** A day of ESPN's schedule changes as each round of a playoff is decided. ESPN itself lets a copy be kept for a second. */
private val ESPN_DAY_KEPT_FOR = 10.minutes

// Hundreds of pieces of artwork as they come.
private const val ARTWORK_BYTES = 256L * 1024 * 1024

// Long, as a screen's artwork comes several pieces at once, maybe over a slow connection, and only its own picture waits.
private val SCREEN_IMAGE_WAIT = 2.minutes

// OkHttp keeps 5 on its own, which a podcast list's artwork filled, closing those [WarmConnections] had opened (2026-12-23).
private const val IDLE_CONNECTIONS = 20

// OkHttp's own.
private const val IDLE_MINUTES = 5L
private val NEWEST_RELEASE = "https://api.github.com/repos/ProductOfAmerica/sideline-radio/releases/latest".toHttpUrl()

/** Each release's files are under its tag here. */
private val RELEASE_DOWNLOADS = "https://github.com/ProductOfAmerica/sideline-radio/releases/download/".toHttpUrl()

/** The SHA-256 of the certificate the releases are signed with, as apksigner prints it for the published 0.6.3 APK (2026-12-31). */
private const val RELEASE_SIGNER = "e41f0c2ed7bee3ddf3809cc9402251369865a2df1a12af8093ab3bc9a32e675e"

class SidelineApp(defaultDispatcher: CoroutineDispatcher = Dispatchers.Default, private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO) :
    Application(),
    AppGraph,
    SingletonImageLoader.Factory {

    // Hand-wired singletons shared by the activity, the service and the widget.

    override val contentApi: ContentApi by lazy { ContentApi(apiClient, API_BASE_URL, SavedCopies(File(cacheDir, "saved"), ioDispatcher), EspnSite(apiClient, ESPN_BASE_URL, ioDispatcher = ioDispatcher, onNoAnswer = ::logNoAnswer)) }

    override val player: PlayerConnection by lazy { PlayerConnection(this, artworkAddresses, core.state) { core.post(PlayEvent.Started(core.intent())) } }

    override val artworkAddresses: ArtworkAddresses by lazy { ArtworkAddresses(File(noBackupFilesDir, "artwork.key")) }

    override val favorites: Favorites by lazy { Favorites(this, contentApi.schoolList) }

    override val car: Car by lazy { Car(this) }

    override val bluetoothOutputs: Flow<Set<String>> by lazy { bluetoothOutputs(this) }

    override val settings: Settings by lazy { Settings(this) }

    override val reminderStore: ReminderStore by lazy { ReminderStore(this) }

    /** Carries out the reminders' plans the [core] hands on, and settles a receiver's or a job's refresh. */
    override val reminding: Reminding get() = wiring.reminding

    override val listeningHistory: ListeningHistory by lazy { ListeningHistory(this, scope) }

    override val versionName: String by lazy { checkNotNull(packageManager.getPackageInfo(packageName, 0).versionName) { "Every build names its version" } }

    // Not backed up: a crash says nothing of another phone.
    override val crashes: CrashFile by lazy { CrashFile({ File(noBackupFilesDir, "crash.txt") }, ioDispatcher) }

    // The media client: its answers are not kept in the API's cache.
    override val releases: Releases by lazy { Releases(this, mediaClient, NEWEST_RELEASE, installed = { versionName }, clock = clock, ioDispatcher = ioDispatcher) }

    override val updates: Updating by lazy {
        val apk = updateApk(this)
        Updating(UpdatePorts(releases, ReleaseDownloads(mediaClient, RELEASE_DOWNLOADS, apk, ioDispatcher), InstallerOnDevice(this, apk, ioDispatcher)), RELEASE_SIGNER, core.state, scope)
    }

    private val apiClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // A busy session's lists come to about 6 MB: the week 1.95 MB and replay pages 0.27 to
            // 0.31 MB (measured 2026-12-05), today's list 0.77 MB (saved 2026-12-05), and episodes, the school list,
            // searches and filtered lists 0.02 to 0.2 MB each. Today's and the week's addresses move
            // on each hour and day, leaving copies nobody asks for until they are pushed out. At over
            // twice that, a list still in use stays, so its refresh is a 304 and not the whole list again.
            .cache(Cache(File(cacheDir, "api"), API_CACHE_BYTES))
            .connectionPool(ConnectionPool(IDLE_CONNECTIONS, IDLE_MINUTES, TimeUnit.MINUTES))
            .addNetworkInterceptor(ApiFreshnessInterceptor(API_BASE_URL.host))
            .addNetworkInterceptor(ApiFreshnessInterceptor(ESPN_BASE_URL.host, listMaxAge = ESPN_DAY_KEPT_FOR))
            .build()
    }

    /**
     * For streams, images and the live score feed. Shares the API client's connection pool but not its
     * disk cache: an endless stream must never be written there, and Coil keeps its own image cache.
     */
    override val mediaClient: OkHttpClient by lazy { apiClient.newBuilder().cache(null).build() }

    override val warmConnections: WarmConnections by lazy { WarmConnections(mediaClient, ioDispatcher = ioDispatcher) }

    /** Whether an activity of this process had its first frame up: one created after it is not held (FirstFrameGate). */
    val firstFrameWasUp: Boolean get() = firstFrameUp.isCompleted

    // Off the main thread, which is busy building the first screen while this runs.
    private val scope = CoroutineScope(SupervisorJob() + defaultDispatcher)

    /** Holds the catalog and what the surfaces list, and mirrors what [mirrorInCore] lists and which hosts are attached. */
    override val core: Core get() = wiring.core

    override val clock: Clock = Clock { kotlin.time.Clock.System.now() }

    /**
     * The live scores as the rows show them, for a surface the core does not select for: its board and the playing game's
     * hold, as it holds them, each change once.
     */
    override val shownBoard: StateFlow<ShownBoard> by lazy {
        fun shown(state: CoreState) = ShownBoard(state.board, state.hold)
        core.state.map(::shown).stateIn(scope, SharingStarted.Eagerly, shown(core.state.value))
    }

    // Images for a car, the media controls and reminders, not the launch screen's: nothing to wait for before making old ones again.
    override val covers: Covers by lazy {
        val files = CachedFiles(File(cacheDir, "artwork"), scope, refreshAfter = null, clock = clock, mostBytes = ARTWORK_BYTES)
        Covers(files, mediaClient, contentApi, remakes = { core.state.value.hosts.remakesOldFiles })
    }

    // Thumbnails made again wait for the first frame, so they never hold up the launch screen or
    // the images it waits for; they run after it, off the main thread.
    private val thumbnails: CachedFiles by lazy { CachedFiles(File(cacheDir, "thumbnails"), scope, refreshAfter = firstFrameUp, clock = clock) }

    /**
     * Done once an activity's first frame is up ([firstFrameShown]): what would compete with it waits for this. There
     * from the start, as the thumbnail store, which can be built before onCreate ends, waits on it.
     */
    private val firstFrameUp = Job()

    private val widgetUpdates: WidgetUpdates by lazy { WidgetUpdates(this, scope, draw = { context -> TonightWidget().updateAll(context) }, receiver = TonightWidgetReceiver::class.java) }

    // After the scope and the clock, which it keeps as it is built.
    private val wiring = CoreWiring(
        clock,
        scope,
        content = { contentApi },
        store = { SnapshotFile(File(filesDir, "snapshot.json")) },
        ports = { ReminderPorts(reminderStore, AlarmsOnDevice(this, clock), NoticesOnDevice(this, clock, covers, scope), DailyWork(this)) },
        transport = { FastcastTransport(mediaClient) },
        zlib = JavaZlibInflater,
        // The link is the main thread's. A screen's stop that releases it first drops the command, as one sent then does.
        play = { item -> ContextCompat.getMainExecutor(this).execute { player.play(item) } },
        widget = { step -> widgetUpdates.perform(step) },
        logScoreStep = ::logScoreStep,
        failure = ::failureReason,
    )

    override fun onCreate() {
        super.onCreate()
        // First, so that a crash in what follows is kept too.
        Thread.setDefaultUncaughtExceptionHandler(CrashKeeper(crashes, version = { versionName }, clock, next = Thread.getDefaultUncaughtExceptionHandler()))
        // Started by a widget, an alarm, the daily job, the player or the game-time service, the process does no
        // more than that asked, and what only reads this device. What else can reach the network waits for a
        // screen (the core's hosts, firstFrameShown): the game-time service follows the widget's live scores with
        // the app closed.
        restoreInCore()
        warmUpFromDevice()
        mirrorInCore()
        watchNetwork()
        buildUpdatesForAudio()
    }

    /**
     * Called by an activity once its first frame is up (its FirstFrameGate let the launch screen go). The first in this
     * process lets old thumbnails be made again, connects to the servers of what is on air and warms up the other tabs.
     */
    override fun firstFrameShown() {
        if (!firstFrameUp.complete()) return
        scope.launch { warmConnections.keepToLive(core.state.map(CoreState::streamsOnAir)) }
        scope.launch {
            warmOtherTabs(favorites.teams, core, clock, this@SidelineApp)
            // Not before the first rows, which count schools by the kept copy (Favorites.sameSchool). After Search's
            // warm-up, which fetches the school list, so that this does not read it a second time (ContentApi.schoolList).
            favorites.keepSameSchool()
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { mediaClient.forImages(within = SCREEN_IMAGE_WAIT) }, cacheStrategy = { SuccessesOnly }))
            add(ThumbnailKeyer())
            add(ThumbnailFetcher.Factory(thumbnails, clock, refreshes = { core.state.value.hosts.remakesOldFiles }))
        }
        .build()

    /**
     * Reads into the [core] what it keeps on this device, off the main thread (finding the files directory can reach the
     * disk): its snapshot, the reminders' `scheduled` key, whether alarms may be exact, and whether a widget is placed.
     */
    private fun restoreInCore() {
        scope.launch { wiring.snapshots.restore() }
        scope.launch { reminding.restore() }
        scope.launch { core.post(ReminderEvent.ExactAlarms(exactAlarmsAllowed())) }
        scope.launch { core.post(WidgetEvent.Placed(widgetUpdates.placed(), mostRows(this@SidelineApp))) }
    }

    /** Keeps the [core]'s copy of the stores' values, for as long as the process lives. What is playing, the media service reports. */
    private fun mirrorInCore() {
        mirror({ favorites.teams }, CoreEvent::StarsRead)
        mirror({ combine(settings.liveScores, settings.tipOffReminders, ::Switches).distinctUntilChanged() }, CoreEvent::SwitchesRead)
    }

    /**
     * Tells the [core] each time the device has a network for apps again, for the next try of the live scores and of the
     * lists that could not load, and has the [warmConnections] made again over it, for as long as the process lives.
     */
    private fun watchNetwork() {
        // Off the main thread, which is building the first screen. Also called once at once, when a network is up.
        scope.launch {
            val connectivity = getSystemService(ConnectivityManager::class.java)
            // Up as the watch starts, it has not come back: nothing failed for the lack of it.
            val returns = NetworkReturns(upAtStart = connectivity.activeNetwork)
            connectivity.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        core.post(ScoreEvent.NetworkReturned)
                        if (returns.cameBack(network)) {
                            core.post(CatalogEvent.NetworkReturned)
                            warmConnections.networkChanged()
                        }
                    }
                },
            )
        }
    }

    /**
     * Builds the [updates] once audio is under way, if no screen has: a play button can start this process while an update
     * that an earlier one left with Android waits for a yes, which would end the audio ([Updating]).
     */
    private fun buildUpdatesForAudio() {
        scope.launch {
            core.state.first { state -> state.audioUnderWay }
            updates
        }
    }

    /** Posts each value of [source] to the [core] as [event] makes it. [source] is made off the main thread: some build the API client. */
    private fun <T> mirror(source: () -> Flow<T>, event: (T) -> CoreEvent) {
        scope.launch { source().collect { value -> core.post(event(value)) } }
    }

    /**
     * Starts what the first image needs that is on this device, so that an activity created next
     * finds it under way or done. Whatever started the process, it opens no connection.
     */
    private fun warmUpFromDevice() {
        // The first image otherwise waits for the loader to be built, its disk cache index to be
        // read and old thumbnails to be cleared. Doing all now, off the main thread, overlaps
        // that with the app drawing itself.
        thread(name = "image-warm-up") {
            SingletonImageLoader.get(this).diskCache?.size
            thumbnails.sweep()
        }
    }
}
