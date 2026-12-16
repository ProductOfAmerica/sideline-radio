package app.sideline.radio.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import app.sideline.radio.core.WidgetStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

// See developer.android.com/reference/android/app/AlarmManager#setWindow(int,%20long,%20long,%20android.app.PendingIntent)
private val INEXACT_WINDOW: Duration = 10.minutes

/**
 * Carries out the widget's plan as the core hands it on ([WidgetStep]): its draws, its redraw's alarm and the game-time service's.
 * The widget's Glance code is in `:ui`, which this module cannot name: [draw] updates every widget placed, and [receiver] is its receiver.
 */
class WidgetUpdates(
    private val app: Context,
    private val scope: CoroutineScope,
    private val draw: suspend (Context) -> Unit,
    private val receiver: Class<out BroadcastReceiver>,
) {

    private val alarms = app.getSystemService(AlarmManager::class.java)

    /** Whether a widget is on the home screen. */
    fun placed(): Boolean = widgetIds().isNotEmpty()

    fun perform(step: WidgetStep) {
        when (step) {
            // A session still running draws it as the plan changes; this starts one for each widget with none.
            WidgetStep.Draw -> scope.launch { draw(app) }

            is WidgetStep.RedrawAt -> redrawAt(step.at, step.exact)

            is WidgetStep.GameTimeAt -> setGameTimeAlarm(app, step.at)

            WidgetStep.StopGameTime -> stopGameTime(app)
        }
    }

    /**
     * Updates the widget at [at], in place of any time set before, or at none when null; on time when [exact], else within
     * the shortest window Android keeps to. Without waking the phone: an update that falls while it sleeps waits until it wakes.
     */
    private fun redrawAt(at: Instant?, exact: Boolean) {
        val ids = widgetIds()
        // As the system asks for an update. Glance's receiver keeps the process alive for it.
        // The extras do not tell one PendingIntent from another, so this is the same one each time.
        val update = Intent(app, receiver)
            .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
        if (at == null) {
            val operation = PendingIntent.getBroadcast(app, 0, update, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE) ?: return
            alarms.cancel(operation)
            operation.cancel()
            return
        }
        val operation = PendingIntent.getBroadcast(app, 0, update, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (exact) {
            alarms.setExact(AlarmManager.RTC, at.toEpochMilliseconds(), operation)
        } else {
            alarms.setWindow(AlarmManager.RTC, at.toEpochMilliseconds(), INEXACT_WINDOW.inWholeMilliseconds, operation)
        }
    }

    private fun widgetIds(): IntArray = AppWidgetManager.getInstance(app).getAppWidgetIds(ComponentName(app, receiver))
}
