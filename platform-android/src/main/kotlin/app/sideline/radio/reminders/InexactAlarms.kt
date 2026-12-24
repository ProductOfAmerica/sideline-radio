package app.sideline.radio.reminders

import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

// How a reminder comes before its game starts though its alarm is not exact, as when Alarms & reminders is off: Android
// may hold such an alarm back, and allows an app few of them.

// Android holds an alarm back for up to three quarters of the time it was set ahead, and never over an hour: see
// AlarmManagerService's maxTriggerTime.
private const val HELD_BACK_SHARE = 0.75
private val HELD_BACK_AT_MOST = 1.hours

/** How late a reminder may come: with half its [LEAD] still to go. */
private val LATE_AT_MOST = LEAD / 2

/**
 * The time to set [reminder]'s alarm for at [now]: its own when that is so near that Android holds the alarm back
 * [LATE_AT_MOST], else a time on the way, the latest whose alarm goes off by the reminder's own. Going off there, it is
 * set again.
 */
internal fun inexactTrigger(reminder: Reminder, now: Instant): Instant {
    val ahead = reminder.at - now
    val heldBack = minOf(ahead * HELD_BACK_SHARE, HELD_BACK_AT_MOST)
    return if (heldBack <= LATE_AT_MOST) reminder.at else maxOf(reminder.at - HELD_BACK_AT_MOST, now + ahead / (1 + HELD_BACK_SHARE))
}

/** How long Android makes this app wait between alarms that are not exact. */
internal fun Context.alarmsApart(): Duration = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) Duration.ZERO else alarmsApart(getSystemService(UsageStatsManager::class.java).appStandbyBucket)

/**
 * How long Android makes an app in [standbyBucket], which says how much it is used, wait between alarms that are not
 * exact. See https://developer.android.com/topic/performance/power/power-details
 */
internal fun alarmsApart(standbyBucket: Int): Duration = when {
    // Ten an hour or more, which a reminder's few do not reach.
    standbyBucket <= UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> Duration.ZERO

    // Two an hour.
    standbyBucket <= UsageStatsManager.STANDBY_BUCKET_FREQUENT -> 30.minutes

    // One an hour.
    standbyBucket <= UsageStatsManager.STANDBY_BUCKET_RARE -> 1.hours

    // One a day.
    else -> 1.days
}
