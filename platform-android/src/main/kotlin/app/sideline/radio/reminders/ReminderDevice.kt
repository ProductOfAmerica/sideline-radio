package app.sideline.radio.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import app.sideline.radio.core.Clock
import app.sideline.radio.core.DailyRefresh
import app.sideline.radio.core.ReminderAlarms
import app.sideline.radio.core.ReminderNotices
import app.sideline.radio.core.ScheduledStore
import app.sideline.radio.data.Crests
import app.sideline.radio.data.Reset
import app.sideline.radio.data.asDocument
import app.sideline.radio.data.edit
import app.sideline.radio.data.listenerPreferences
import app.sideline.radio.platform.R
import app.sideline.radio.playIntent
import app.sideline.radio.playback.Covers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.toJavaDuration

// The core's reminders as they reach this device: the ports Reminding carries a plan out through.

// One instance per process, as DataStore requires. A damaged file starts again empty and marked, as every store of the
// listener's does: the alarms are then listed again by the next plan, and the permission is asked for once more.
private val Context.remindersStore: DataStore<Preferences> by listenerPreferences("reminders")

private const val TAG = "SidelineReminders"

private const val CHANNEL = "tip_off_reminders"

private const val EXTRA_TITLE = "app.sideline.radio.reminders.TITLE"
private const val EXTRA_SPORT = "app.sideline.radio.reminders.SPORT"
private const val EXTRA_STARTS_AT = "app.sideline.radio.reminders.STARTS_AT"
private const val EXTRA_SOURCES = "app.sideline.radio.reminders.SOURCES"
private const val EXTRA_CRESTS = "app.sideline.radio.reminders.CRESTS"

/** The side of a notification's large icon in pixels, over the 48 dp it is shown at on the densest screen. */
private const val ICON_PIXELS = 256

/** How long a reminder waits for its picture: well within what a broadcast receiver is given. */
private val PICTURE_WAIT = 4.seconds

private val CRESTS_JSON = Json { ignoreUnknownKeys = true }

/** The broadcasts whose alarm is set and has not gone off, so each can be cancelled or set again. */
private val SCHEDULED = stringSetPreferencesKey("scheduled")
private val ASKED = booleanPreferencesKey("asked_for_notifications")
private val OFFERED_EXACT = booleanPreferencesKey("offered_exact_alarms")

private const val DAILY_WORK = "tip-off-reminders"

/** The `reminders` store: the plan's `scheduled` key, whether notifications were asked for, and whether exact alarms were offered. */
class ReminderStore internal constructor(store: DataStore<Preferences>) : ScheduledStore {
    private val document = store.asDocument()

    /** Whether the store could not be read and was emptied, and the listener not yet told. */
    val reset: Flow<Reset> = document.reset

    constructor(context: Context) : this(context.remindersStore)

    override suspend fun read(): Set<String> = document.data.first()[SCHEDULED].orEmpty()

    override suspend fun write(scheduled: Set<String>?) {
        document.edit { preferences -> if (scheduled == null) preferences.remove(SCHEDULED) else preferences[SCHEDULED] = scheduled }
    }

    suspend fun askedForNotifications(): Boolean = document.data.first()[ASKED] ?: false

    suspend fun markAskedForNotifications() {
        document.edit { it[ASKED] = true }
    }

    /**
     * Marks exact alarms offered. True only the first time ever, so the offer is made once whichever of the places that
     * make it gets there first: DataStore applies one change at a time.
     */
    suspend fun claimExactAlarmsOffer(): Boolean {
        var first = false
        document.edit { preferences ->
            first = preferences[OFFERED_EXACT] != true
            preferences[OFFERED_EXACT] = true
        }
        return first
    }

    suspend fun acknowledgeReset() {
        document.acknowledgeReset()
    }
}

/** The reminders' alarms, set as [clock] tells the time. Each broadcast has its own, told apart by the intent's data; extras do not count. */
class AlarmsOnDevice(private val context: Context, private val clock: Clock) : ReminderAlarms {
    private val manager = context.getSystemService(AlarmManager::class.java)

    override fun set(reminder: Reminder, exact: Boolean) = unlessRefused {
        val intent = intent(reminder.contentUid)
            .putExtra(EXTRA_TITLE, reminder.title)
            .putExtra(EXTRA_SPORT, reminder.sport)
            .putExtra(EXTRA_STARTS_AT, reminder.startsAt.toEpochMilliseconds())
            .putExtra(EXTRA_SOURCES, reminder.sourceUids.toTypedArray())
            .putExtra(EXTRA_CRESTS, reminder.crests?.let { CRESTS_JSON.encodeToString(Crests.serializer(), it) })
        val operation = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // One already due goes off at once: Android fires an alarm set in the past straight away.
        if (exact) {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.at.toEpochMilliseconds(), operation)
        } else {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, inexactTrigger(reminder, clock.now()).toEpochMilliseconds(), operation)
        }
    }

    override fun cancel(contentUid: String) = unlessRefused {
        val operation = PendingIntent.getBroadcast(context, 0, intent(contentUid), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)
            ?: return@unlessRefused
        manager.cancel(operation)
        operation.cancel()
    }

    /**
     * Makes [change], or goes without it when Android refuses it, as it does an alarm past the number an app may have
     * and an intent too large to hand over. Let through, the exception would end the process.
     */
    // Android reports an intent too large as a plain RuntimeException.
    @Suppress("TooGenericExceptionCaught")
    private inline fun unlessRefused(change: () -> Unit) {
        try {
            change()
        } catch (exception: RuntimeException) {
            Log.w(TAG, "Android refused a change to a reminder's alarm", exception)
        }
    }

    private fun intent(contentUid: String): Intent = Intent(context, ReminderReceiver::class.java).setData(reminderUri(contentUid))
}

/**
 * The reminders' notifications, in their own channel, each start written in the zone [clock] gives, with the picture of
 * its teams that [covers] makes, on [background], for its large icon.
 */
class NoticesOnDevice(private val context: Context, private val clock: Clock, private val covers: Covers, private val background: CoroutineScope) : ReminderNotices {
    override fun makeChannel() {
        val channel = NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
            .setName("Game reminders")
            .setDescription(REMINDER_EXPLANATION)
            .build()
        NotificationManagerCompat.from(context).createNotificationChannel(channel)
    }

    override suspend fun show(reminder: Reminder) {
        // Refused or not yet asked. Android would drop the notification anyway.
        if (!context.notificationsPermitted()) return
        makeChannel()
        val open = PendingIntent.getActivity(
            context,
            0,
            // The data keeps each reminder's tap apart from the others'.
            playIntent(context, reminder.contentUid).setData(reminderUri(reminder.contentUid)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_sideline)
            .setContentTitle(reminder.title)
            .setContentText(reminder.line(clock.zone()))
            .setLargeIcon(reminder.crests?.let { picture(it) })
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(reminder.contentUid, 0, notification)
    }

    /** The picture of [crests], or null when it cannot be had in [PICTURE_WAIT]: the reminder goes out without it. */
    private suspend fun picture(crests: Crests): Bitmap? {
        // Apart from this call, so that a slow download holds the reminder back no longer: it goes on, and is kept.
        val made = background.async { covers.bitmap(crests, ICON_PIXELS) }
        return withTimeoutOrNull(PICTURE_WAIT) { made.await() }
    }
}

/**
 * Whether a reminder posted now would be seen: notifications allowed for the app (the
 * permission, from Android 13) and its reminders channel not switched off in Android's settings.
 */
fun Context.reminderNotificationsShown(): Boolean {
    val manager = NotificationManagerCompat.from(this)
    // Null until the first plan makes the channel, and a channel not made yet is not switched off.
    return notificationsPermitted() && manager.areNotificationsEnabled() && manager.getNotificationChannelCompat(CHANNEL)?.importance != NotificationManagerCompat.IMPORTANCE_NONE
}

/** The once-a-day job, [ReminderWorker], kept as WorkManager's unique periodic work. */
class DailyWork(private val context: Context) : DailyRefresh {
    override fun keep(on: Boolean) {
        val work = WorkManager.getInstance(context)
        if (on) work.enqueueUniquePeriodicWork(DAILY_WORK, ExistingPeriodicWorkPolicy.KEEP, daily()) else work.cancelUniqueWork(DAILY_WORK)
    }

    private fun daily(): PeriodicWorkRequest = PeriodicWorkRequestBuilder<ReminderWorker>(1.days.toJavaDuration())
        // The app has just asked; the first run in the background is a day from now.
        .setInitialDelay(1.days.toJavaDuration())
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
}

/** Whether the notification permission is granted, which Android asks for from 13. */
internal fun Context.notificationsPermitted(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

/** The reminder an alarm carries, as [AlarmsOnDevice] set it, and as 0.3 did. */
internal fun Intent.toReminder(): Reminder {
    require(hasExtra(EXTRA_STARTS_AT)) { "A reminder alarm carries its start time" }
    val startsAt = Instant.fromEpochMilliseconds(getLongExtra(EXTRA_STARTS_AT, 0))
    return Reminder(
        contentUid = requireNotNull(data?.schemeSpecificPart) { "A reminder alarm carries its broadcast in its data" },
        at = startsAt.minus(LEAD),
        startsAt = startsAt,
        title = requireNotNull(getStringExtra(EXTRA_TITLE)) { "A reminder alarm carries its title" },
        sport = getStringExtra(EXTRA_SPORT),
        sourceUids = getStringArrayExtra(EXTRA_SOURCES).orEmpty().toList(),
        crests = getStringExtra(EXTRA_CRESTS)?.let(::crestsIn),
    )
}

/** [EXTRA_CRESTS] read back, or null for one a newer build set, as an older one installed over it may be handed. */
// The reminder then goes out without its picture.
@Suppress("NullForError")
private fun crestsIn(json: String): Crests? = try {
    CRESTS_JSON.decodeFromString(Crests.serializer(), json)
} catch (_: SerializationException) {
    null
}

private fun reminderUri(contentUid: String): Uri = Uri.fromParts("sideline-reminder", contentUid, null)
