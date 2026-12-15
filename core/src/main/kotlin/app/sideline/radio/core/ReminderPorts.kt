package app.sideline.radio.core

import app.sideline.radio.reminders.Reminder

// Where the reminders' plan reaches the device, as Reminding carries it out.

/** The ports a plan is carried out through. */
data class ReminderPorts(val store: ScheduledStore, val alarms: ReminderAlarms, val notices: ReminderNotices, val daily: DailyRefresh)

/** The `reminders` store's `scheduled` key: the broadcasts whose alarm is set and has not gone off. Each throws an IOException when the storage fails. */
interface ScheduledStore {
    suspend fun read(): Set<String>

    /** Keeps [scheduled] as the key, or removes the key when null. */
    suspend fun write(scheduled: Set<String>?)
}

/** The device's alarms, one for each reminder, found again by its broadcast ([Reminder.contentUid]) alone. */
interface ReminderAlarms {
    /** Sets [reminder]'s alarm for [Reminder.at], in place of any its broadcast has: on time when [exact], else whenever the device allows. */
    fun set(reminder: Reminder, exact: Boolean)

    /** Cancels the alarm of the broadcast [contentUid], if one is set. */
    fun cancel(contentUid: String)
}

/** The device's notifications for reminders. */
interface ReminderNotices {
    /** Makes the reminders' channel, so that its settings can be changed before the first reminder. */
    fun makeChannel()

    /** Shows [reminder], unless the device does not let the app post notifications. */
    fun show(reminder: Reminder)
}

/** The once-a-day job that asks for the starred teams' week ([ReminderRefresh.Daily]). */
fun interface DailyRefresh {
    /** Keeps it scheduled, its first run a day from now when it is not, or stops it. */
    fun keep(on: Boolean)
}
