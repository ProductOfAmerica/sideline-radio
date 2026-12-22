package app.sideline.radio.widget

import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.sideline.radio.AppGraph
import app.sideline.radio.MAIN_ACTIVITY
import app.sideline.radio.core.Core
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.Host
import app.sideline.radio.core.Listed
import app.sideline.radio.core.SurfaceEvent
import app.sideline.radio.core.gameTimeDue
import app.sideline.radio.core.gameTimeRuns
import app.sideline.radio.core.shown
import app.sideline.radio.platform.R
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Instant

private const val TAG = "SidelineScores"
private const val CHANNEL = "live_scores"

// The channel and the service's own notification, which carries no score.
private const val NAME = "Widget updates"
private const val NOTIFICATION_ID = 1

/**
 * Keeps the widget's games followed while the app is closed: it lists them in the core ([Listed.Widget]), which follows
 * their live scores, for as long as [gameTimeRuns] says, with the socket closed while the display is off. Started by an
 * exact alarm at a starred team's game, which the widget's plan sets ([setGameTimeAlarm]), or by the app on screen
 * with a widget placed ([gameTimeDue]); the widget's removal stops it.
 */
class GameTimeService(defaultDispatcher: CoroutineDispatcher = Dispatchers.Default) : Service() {
    private val scope = CoroutineScope(SupervisorJob() + defaultDispatcher)

    // Main thread only, where the starts come. Null while no follow runs.
    private var following: GameTimeFollow? = null

    /** Whether the device is interactive, which its display being on stands for (see PowerManager.isInteractive). */
    private val interactive = MutableStateFlow(true)

    private val display = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            interactive.value = intent.action == Intent.ACTION_SCREEN_ON
        }
    }

    private val graph: AppGraph get() = application as AppGraph

    override fun onCreate() {
        super.onCreate()
        makeChannel(this)
        graph.core.post(CoreEvent.Attached(Host.GameTime))
        interactive.value = getSystemService(PowerManager::class.java).isInteractive
        // Sent only to a receiver registered at run time.
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        ContextCompat.registerReceiver(this, display, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // At each start, as Android requires of startForegroundService, even when already running.
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        val running = following
        following = running.started(startId)
        if (running == null) {
            Log.i(TAG, "game-time service started")
            startFollowing()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Log.i(TAG, "game-time service stopped")
        unregisterReceiver(display)
        scope.cancel()
        graph.core.post(CoreEvent.Detached(Host.GameTime))
        super.onDestroy()
    }

    /** Follows the widget's games, then follows them again or stops, as [GameTimeFollow.ended] says. */
    private fun startFollowing() {
        scope.launch {
            do {
                follow(graph.core)
                // On the main thread, so that no start comes between reading the follow and acting on it.
                val again = withContext(Dispatchers.Main) { followsAgain() }
            } while (again)
        }
    }

    /** Ends the follow that ran: true when a start came during it, so the widget's games are followed again; else the service stops. */
    private fun followsAgain(): Boolean {
        val ended = checkNotNull(following) { "A follow ended with none running" }
        following = ended.ended()
        if (following == null) {
            stopSelfResult(ended.newestStartId)
            return false
        }
        Log.i(TAG, "a start came during the follow: following the widget's games again")
        return true
    }

    /**
     * Follows the widget's games until [gameTimeRuns] says no more: the core wakes at each moment one of their rows reads
     * otherwise, whatever the display, and follows their live scores while it is on.
     */
    private suspend fun follow(core: Core) {
        val surface = core.surface()
        try {
            coroutineScope {
                launch {
                    interactive.collect { on ->
                        // The phone may have slept past a wake, with a topic still current and a socket long silent.
                        if (on) core.post(SurfaceEvent.Woke)
                        core.after(SurfaceEvent.Lists(surface, Listed.Widget(wantsScores = on)))
                    }
                }
                launch { interactive.collect { on -> Log.i(TAG, if (on) "display on: following the widget's games" else "display off: letting the widget's games go") } }
                launch { core.shown(surface) }
                core.state.first { state -> gameTimeRuns(state, surface) == false }
                // The listing, the log and the showing, which never end of themselves.
                coroutineContext.cancelChildren()
            }
        } finally {
            core.post(SurfaceEvent.Lists(surface, listed = null))
        }
    }
}

/**
 * Each time the app on screen asks [gameTimeDue], with scores on: as it comes on screen, as they are switched on, and at
 * each value of [changes], the other inputs of the rule that change while it is on screen.
 */
fun gameTimeAsks(scoresOn: Flow<Boolean>, changes: Flow<*>): Flow<Unit> = combine(scoresOn.distinctUntilChanged(), changes) { on, _ -> on }.filter { on -> on }.map { }

/** Starts the game-time service, from the app on screen. */
fun startGameTime(context: Context) {
    ContextCompat.startForegroundService(context, Intent(context, GameTimeService::class.java))
}

/**
 * Starts the game-time service at [at] with an exact alarm, which Android lets start one with the app closed, as
 * the reminders' alarms are set; in place of any set before, and none when null, as the widget's plan hands it on
 * (WidgetStep.GameTimeAt), which gives none while exact alarms are not allowed.
 */
fun setGameTimeAlarm(context: Context, at: Instant?) {
    val alarms = context.getSystemService(AlarmManager::class.java)
    val start = Intent(context, GameTimeService::class.java)
    if (at == null) {
        val operation = PendingIntent.getForegroundService(context, 0, start, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE) ?: return
        alarms.cancel(operation)
        operation.cancel()
        return
    }
    val operation = PendingIntent.getForegroundService(context, 0, start, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilliseconds(), operation)
}

private fun makeChannel(context: Context) {
    val channel = NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
        .setName(NAME)
        .setDescription("The notice shown while the widget's games update. It has no scores.")
        .build()
    NotificationManagerCompat.from(context).createNotificationChannel(channel)
}

/** The service's notification, in the channel [makeChannel] made. */
private fun notification(context: Context): Notification {
    val open = PendingIntent.getActivity(context, 0, Intent().setClassName(context, MAIN_ACTIVITY), PendingIntent.FLAG_IMMUTABLE)
    return NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_sideline)
        .setContentTitle(NAME)
        .setContentText("Keeping the widget's games up to date")
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setContentIntent(open)
        .setOngoing(true)
        .build()
}
