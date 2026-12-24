package app.sideline.radio.core

import app.sideline.radio.reminders.Reminder

// Where the reminders' plan reaches the device, as Reminding carries it out.

/**
 * The ports a plan is carried out through. [Reminding] calls them one step at a time, in the order of the plan, from a
 * coroutine of the core's scope.
 */
data class ReminderPorts(val store: ScheduledStore, val alarms: ReminderAlarms, val notices: ReminderNotices, val daily: DailyRefresh)

/**
 * The `reminders` store's `scheduled` key: the broadcasts whose alarm is set and has not gone off. Each suspends
 * until the storage has answered or kept the key, and throws an IOException when the storage fails: a read that
 * fails makes the plan wait for the next process, and a write that fails stops the rest of the plan.
 */
interface ScheduledStore {
    suspend fun read(): Set<String>

    /** Keeps [scheduled] as the key, or removes the key when null. */
    suspend fun write(scheduled: Set<String>?)
}

/** The device's alarms, one for each reminder, found again by its broadcast ([Reminder.contentUid]) alone. Neither call suspends or throws. */
interface ReminderAlarms {
    /**
     * Sets [reminder]'s alarm, in place of any its broadcast has: for [Reminder.at] when [exact], else so that it goes off
     * before the start however long the device holds it back, which can be before [Reminder.at] ([ReminderEvent.Fired]).
     */
    fun set(reminder: Reminder, exact: Boolean)

    /** Cancels the alarm of the broadcast [contentUid], if one is set. */
    fun cancel(contentUid: String)
}

/** The device's notifications for reminders. Neither call throws. */
interface ReminderNotices {
    /** Makes the reminders' channel, so that its settings can be changed before the first reminder. */
    fun makeChannel()

    /** Shows [reminder], unless the device does not let the app post notifications. Suspends no longer than a receiver is given. */
    suspend fun show(reminder: Reminder)
}

/** The once-a-day job that asks for the starred teams' week ([ReminderRefresh.Daily]). Does not suspend or throw. */
fun interface DailyRefresh {
    /** Keeps it scheduled, its first run a day from now when it is not, or stops it. */
    fun keep(on: Boolean)
}
