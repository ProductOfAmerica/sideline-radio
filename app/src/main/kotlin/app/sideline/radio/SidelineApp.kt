package app.sideline.radio

import android.net.ConnectivityManager
import android.net.Network
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.updateAll
import app.sideline.radio.core.CatalogFetches
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.CoreStep
import app.sideline.radio.core.PlayEvent
import app.sideline.radio.core.ReminderEvent
import app.sideline.radio.core.ReminderPorts
import app.sideline.radio.core.Reminding
import app.sideline.radio.core.ScoreEvent
import app.sideline.radio.core.ScoreLink
import app.sideline.radio.core.ScoreStep
import app.sideline.radio.core.Snapshots
import app.sideline.radio.core.Switches
import app.sideline.radio.core.Waker
import app.sideline.radio.core.WidgetEvent
import app.sideline.radio.core.WidgetStep
import app.sideline.radio.core.remakesOldFiles
import app.sideline.radio.data.CachedFiles
import app.sideline.radio.data.Car
import app.sideline.radio.data.Favorites
import app.sideline.radio.data.ListeningHistory
import app.sideline.radio.data.Settings
import app.sideline.radio.data.SnapshotFile
import app.sideline.radio.data.api.ApiFreshnessInterceptor
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.scores.FastcastTransport
import app.sideline.radio.data.scores.JavaZlibInflater
import app.sideline.radio.data.scores.logScoreStep
import app.sideline.radio.playback.ArtworkAddresses
import app.sideline.radio.playback.PlayerConnection
import app.sideline.radio.reminders.AlarmsOnDevice
import app.sideline.radio.reminders.DailyWork
import app.sideline.radio.reminders.NoticesOnDevice
import app.sideline.radio.reminders.ReminderStore
import app.sideline.radio.rules.ShownBoard
import app.sideline.radio.ui.components.SuccessesOnly
import app.sideline.radio.ui.components.ThumbnailFetcher
import app.sideline.radio.ui.components.ThumbnailKeyer
import app.sideline.radio.ui.components.failureReason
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import okhttp3.Cache
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.File
import kotlin.concurrent.thread

private val API_BASE_URL = "https://orange-content-api-staging.sidearmsports.com/".toHttpUrl()
private const val API_CACHE_BYTES = 16L * 1024 * 1024

class SidelineApp(defaultDispatcher: CoroutineDispatcher = Dispatchers.Default) :
    AppGraph(),
    SingletonImageLoader.Factory {

    // Hand-wired singletons shared by the activity and, later, the service and widget.

    override val contentApi: ContentApi by lazy { ContentApi(apiClient, API_BASE_URL, savedDir = File(cacheDir, "saved")) }

    override val player: PlayerConnection by lazy { PlayerConnection(this, artworkAddresses, core.state) { core.post(PlayEvent.Started(core.intent())) } }

    override val artworkAddresses: ArtworkAddresses by lazy { ArtworkAddresses(File(noBackupFilesDir, "artwork.key")) }

    override val favorites: Favorites by lazy { Favorites(this, contentApi.schoolList) }

    override val car: Car by lazy { Car(this) }

    override val settings: Settings by lazy { Settings(this) }

    override val reminderStore: ReminderStore by lazy { ReminderStore(this) }

    override val reminderNotices: NoticesOnDevice by lazy { NoticesOnDevice(this) }

    /** Carries out the reminders' plans the [core] hands on, and settles a receiver's or a job's refresh. */
    override val reminding: Reminding by lazy {
        val ports = ReminderPorts(reminderStore, AlarmsOnDevice(this), reminderNotices, DailyWork(this))
        Reminding(snapshots, ports, scope, post = { event -> core.post(event) })
    }

    override val listeningHistory: ListeningHistory by lazy { ListeningHistory(this) }

    private val widgetUpdates: WidgetUpdates by lazy { WidgetUpdates(this, scope, draw = { context -> TonightWidget().updateAll(context) }, receiver = TonightWidgetReceiver::class.java) }

    private val apiClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // A busy session's lists come to about 6 MB: the week 1.95 MB and replay pages 0.27 to
            // 0.31 MB (measured 2026-12-05), today's list 0.77 MB (saved 2026-12-05), and episodes, the school list,
            // searches and filtered lists 0.02 to 0.2 MB each. Today's and the week's addresses move
            // on each hour and day, leaving copies nobody asks for until they are pushed out. At over
            // twice that, a list still in use stays, so its refresh is a 304 and not the whole list again.
            .cache(Cache(File(cacheDir, "api"), API_CACHE_BYTES))
            .addNetworkInterceptor(ApiFreshnessInterceptor(API_BASE_URL.host))
            .build()
    }

    /**
     * For streams, images and the live score feed. Shares the API client's connection pool but not its
     * disk cache: an endless stream must never be written there, and Coil keeps its own image cache.
     */
    override val mediaClient: OkHttpClient by lazy { apiClient.newBuilder().cache(null).build() }

    /** Whether an activity of this process had its first frame up: one created after it is not held (FirstFrameGate). */
    val firstFrameWasUp: Boolean get() = firstFrameUp.isCompleted

    // Off the main thread, which is busy building the first screen while this runs.
    private val scope = CoroutineScope(SupervisorJob() + defaultDispatcher)

    /** Holds the catalog and what the surfaces list, and mirrors what [mirrorInCore] lists and which hosts are attached. */
    override val core: Core by lazy {
        Core(clock, scope) { step ->
            when (step) {
                is CoreStep.FetchList -> catalogFetches.perform(step)

                is CoreStep.WakeAt -> waker.perform(step)

                is CoreStep.Persist -> snapshots.perform(step)

                is CoreStep.Remind -> reminding.perform(step)

                is ScoreStep -> {
                    logScoreStep(step)
                    scoreLink.perform(step)
                }

                // The link is the main thread's. A screen's stop that releases it first drops the command, as one sent then does.
                is CoreStep.Play -> ContextCompat.getMainExecutor(this).execute { player.play(step.item) }

                is WidgetStep -> widgetUpdates.perform(step)
            }
        }
    }

    /**
     * The live scores as the rows show them, for a surface the core does not select for: its board and the playing game's
     * hold, as it holds them, each change once.
     */
    override val shownBoard: StateFlow<ShownBoard> by lazy {
        fun shown(state: CoreState) = ShownBoard(state.board, state.hold)
        core.state.map(::shown).stateIn(scope, SharingStarted.Eagerly, shown(core.state.value))
    }

    /**
     * Done once an activity's first frame is up ([firstFrameShown]): what would compete with it waits for this. There
     * from the start, as the thumbnail store, which can be built before onCreate ends, waits on it.
     */
    private val firstFrameUp = Job()

    private val clock = Clock { kotlin.time.Clock.System.now() }

    private val waker: Waker by lazy { Waker(scope, clock, post = { event -> core.post(event) }) }

    private val snapshots: Snapshots by lazy {
        // 0.3 kept the reminders' broadcasts in reminders.json and today's list in schedule.json, read in when no
        // snapshot is kept yet. Nothing reads its widget-games.json, the games its widget last drew.
        val file = SnapshotFile(
            File(filesDir, "snapshot.json"),
            legacyStarred = File(filesDir, "reminders.json"),
            legacyToday = File(cacheDir, "saved/schedule.json"),
            legacyUnread = listOf(File(noBackupFilesDir, "widget-games.json")),
        )
        Snapshots(file, scope, post = { event -> core.post(event) })
    }

    private val scoreLink: ScoreLink by lazy { ScoreLink(FastcastTransport(mediaClient), JavaZlibInflater, scope, clock, post = { event -> core.post(event) }) }

    private val catalogFetches: CatalogFetches by lazy { CatalogFetches(contentApi, scope, clock, TimeZone::currentSystemDefault, post = { event -> core.post(event) }, failure = ::failureReason) }

    // Thumbnails made again wait for the first frame, so they never hold up the launch screen or
    // the images it waits for; they run after it, off the main thread.
    private val thumbnails: CachedFiles by lazy { CachedFiles(File(cacheDir, "thumbnails"), scope, refreshAfter = firstFrameUp) }

    override fun onCreate() {
        super.onCreate()
        // Started by a widget, an alarm, the daily job, the player or the game-time service, the process does no
        // more than that asked, and what only reads this device. What else can reach the network waits for a
        // screen (the core's hosts, firstFrameShown): the game-time service follows the widget's live scores with
        // the app closed.
        restoreInCore()
        warmUpFromDevice()
        mirrorInCore()
        watchNetworkForScores()
    }

    /**
     * Called by an activity once its first frame is up (its FirstFrameGate let the launch screen go). The first in this
     * process lets old thumbnails be made again and warms up the other tabs.
     */
    override fun firstFrameShown() {
        if (!firstFrameUp.complete()) return
        scope.launch {
            warmOtherTabs()
            // Not before the first rows, which count schools by the kept copy (Favorites.sameSchool). After Search's
            // warm-up, which fetches the school list, so that this does not read it a second time (ContentApi.schoolList).
            favorites.keepSameSchool()
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { mediaClient }, cacheStrategy = { SuccessesOnly }))
            add(ThumbnailKeyer())
            add(ThumbnailFetcher.Factory(thumbnails, refreshes = { core.state.value.hosts.remakesOldFiles }))
        }
        .build()

    /**
     * Reads into the [core] what it keeps on this device, off the main thread (finding the files directory can reach the
     * disk): its snapshot, the reminders' `scheduled` key, whether alarms may be exact, and whether a widget is placed.
     */
    private fun restoreInCore() {
        scope.launch { snapshots.restore() }
        scope.launch { reminding.restore() }
        scope.launch { core.post(ReminderEvent.ExactAlarms(exactAlarmsAllowed())) }
        scope.launch { core.post(WidgetEvent.Placed(widgetUpdates.placed(), mostRows(this@SidelineApp))) }
    }

    /** Keeps the [core]'s copy of the stores' values, for as long as the process lives. What is playing, the media service reports. */
    private fun mirrorInCore() {
        mirror({ favorites.teams }, CoreEvent::StarsRead)
        mirror({ combine(settings.liveScores, settings.tipOffReminders, ::Switches).distinctUntilChanged() }, CoreEvent::SwitchesRead)
    }

    /** Tells the [core] each time the device has a network for apps again, for the live scores' next try, for as long as the process lives. */
    private fun watchNetworkForScores() {
        // Off the main thread, which is building the first screen. Also called once at once, when a network is up.
        scope.launch {
            getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        core.post(ScoreEvent.NetworkReturned)
                    }
                },
            )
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
