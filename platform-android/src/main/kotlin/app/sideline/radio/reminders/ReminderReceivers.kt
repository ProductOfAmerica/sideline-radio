package app.sideline.radio.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.sideline.radio.AppGraph
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.Host
import app.sideline.radio.core.ReminderEvent
import app.sideline.radio.core.ReminderRefresh
import app.sideline.radio.exactAlarmsAllowed

/** A reminder's alarm went off: the core checks it and shows it if it is still due. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as AppGraph
        val reminder = intent.toReminder()
        app.reminding.settle(app.core, goAsync()::finish) { ticket -> ReminderEvent.Fired(reminder, ticket) }
    }
}

/**
 * The phone restarted, which clears every alarm; the app was updated, which drops its exact alarms when the update takes
 * the permission for them away (as from 0.3.0); or the app was allowed exact alarms.
 */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as AppGraph
        // Read again: allowing exact alarms is one of the reasons this runs.
        app.core.post(ReminderEvent.ExactAlarms(app.exactAlarmsAllowed()))
        // From what is kept on the phone: no request leaves it.
        app.reminding.settle(app.core, goAsync()::finish) { ticket -> ReminderEvent.Asked(ReminderRefresh.Restart, ticket) }
    }
}

/** Once a day, the starred teams' week from the server. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as AppGraph
        app.core.post(CoreEvent.Attached(Host.DailyJob))
        try {
            val answered = app.reminding.settle(app.core) { ticket -> ReminderEvent.Asked(ReminderRefresh.Daily, ticket) }
            // No retry: one request a day is the limit, and the next day's run asks for the same week.
            return if (answered) Result.success() else Result.failure()
        } finally {
            app.core.post(CoreEvent.Detached(Host.DailyJob))
        }
    }
}
