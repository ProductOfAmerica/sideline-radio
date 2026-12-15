package app.sideline.radio

import android.app.AlarmManager
import android.content.Context
import android.os.Build

/**
 * Whether this app may set an exact alarm: from Android 12, whether the listener allows SCHEDULE_EXACT_ALARM in
 * "Alarms & reminders". Refusing it stops the app, so the answer holds for the rest of the process until it is
 * allowed. See developer.android.com/reference/android/app/AlarmManager#canScheduleExactAlarms()
 */
fun AlarmManager.exactAllowed(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || canScheduleExactAlarms()

/** [exactAllowed], for the reminders' alarms: as the platform says now. */
fun Context.exactAlarmsAllowed(): Boolean = getSystemService(AlarmManager::class.java).exactAllowed()
