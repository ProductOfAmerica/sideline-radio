package app.sideline.radio.playback

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.nowPlaying
import app.sideline.radio.data.scores.ScoreState
import app.sideline.radio.openPlayerIntent
import app.sideline.radio.platform.R
import app.sideline.radio.reminders.notificationsPermitted
import app.sideline.radio.rules.detail
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val CHANNEL = "pinned_score"

// Apart from the game-time service's (1) and the media service's (1001). The reminders' are tagged.
private const val NOTIFICATION_ID = 2

private const val ACTION_UNPIN = "app.sideline.radio.UNPIN_SCORE"

// The scheme of the data that names the broadcast an unpin is for.
private const val SCHEME = "sideline-pin"

/**
 * The playing game's score pinned as a Live Update, from [state], collected in [scope] until [release]: shown while
 * [pinnedScore] gives one, Android lets the app post promoted notifications and notifications are permitted. Unpin, or
 * a swipe, takes it away for that broadcast for as long as this lives. Made as the service starts, it takes away a pin
 * an earlier process left behind. Main thread only, [scope]'s too.
 */
internal class ScorePin(
    private val context: Context,
    state: Flow<CoreState>,
    scope: CoroutineScope,
    selecting: CoroutineDispatcher = Dispatchers.Default,
) {
    private val notifications = NotificationManagerCompat.from(context)

    /** The broadcasts whose pin the listener took away. */
    private val unpinned = mutableSetOf<String>()

    private var wanted: PinnedScore? = null

    private val unpin = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            unpinned += requireNotNull(intent.data?.schemeSpecificPart) { "An unpin carries its broadcast in its data" }
            show()
        }
    }

    private val showing: Job

    init {
        notifications.cancel(NOTIFICATION_ID)
        val filter = IntentFilter(ACTION_UNPIN).apply { addDataScheme(SCHEME) }
        ContextCompat.registerReceiver(context, unpin, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        showing = scope.launch {
            state.map(::pinnedScore).distinctUntilChanged().flowOn(selecting).collect { next ->
                wanted = next
                show()
            }
        }
    }

    /** As the service ends: the pin goes with it. */
    fun release() {
        showing.cancel()
        context.unregisterReceiver(unpin)
        notifications.cancel(NOTIFICATION_ID)
    }

    private fun show() {
        val pin = wanted?.takeUnless { it.mediaId in unpinned }
        if (pin != null && mayPin()) post(pin) else notifications.cancel(NOTIFICATION_ID)
    }

    private fun mayPin(): Boolean = context.notificationsPermitted() && notifications.canPostPromotedNotifications()

    // Android takes "" as a chip with no text, where it fills a null one from the notification's time.
    @Suppress("PlaceholderFallback")
    private fun post(pin: PinnedScore) {
        val channel = NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName("Pinned score")
            .setDescription("The score of the game you are listening to")
            .build()
        notifications.createNotificationChannel(channel)
        val open = PendingIntent.getActivity(context, 0, openPlayerIntent(context), PendingIntent.FLAG_IMMUTABLE)
        // For the Unpin action and the swipe alike. The package makes it reach a receiver registered at run time.
        val data = Uri.fromParts(SCHEME, pin.mediaId, null)
        val dismiss = PendingIntent.getBroadcast(context, 0, Intent(ACTION_UNPIN, data).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_sideline)
            .setContentTitle(pin.title)
            .setContentText(pin.line)
            .setContentIntent(open)
            // A score is not private: the lock screen shows it.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(true)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(pin.chip.orEmpty())
            .setDeleteIntent(dismiss)
            .addAction(0, "Unpin", dismiss)
            .build()
        notifications.notify(NOTIFICATION_ID, notification)
    }
}

/**
 * What the pin of the broadcast [mediaId] says: the media card's [title], its second [line], and the status bar
 * [chip]'s score, null for none.
 */
internal data class PinnedScore(val mediaId: String, val title: String, val line: String, val chip: String?)

/**
 * The score to pin in [state]: that of the game played live, while a pause control shows for its broadcast
 * ([app.sideline.radio.core.NowPlaying.pausableId]) and until the game is over as heard. Null for none.
 */
internal fun pinnedScore(state: CoreState): PinnedScore? {
    val playing = nowPlaying(state)
    val id = playing.pausableId
    val score = playing.score?.takeUnless { it.state == ScoreState.Final }
    if (id == null || score == null) return null
    // A chip has no room to say that a score is old.
    val chip = "${score.homeScore}-${score.awayScore}".takeUnless { score.state is ScoreState.AsOf }
    return PinnedScore(mediaId = id, title = score.title, line = score.detail(state.zone), chip = chip)
}
