package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.reminders.Reminder
import kotlin.time.Duration
import kotlin.time.Instant

/** Why the reminders are worked out again, which decides what is asked of the server first. */
enum class ReminderRefresh(
    /** The lists asked for before the plan is worked out: none for a restart, which asks the server nothing. */
    internal val lists: Set<CatalogList>,
) {
    /** The app came on screen, or the listener changed their teams or the switch while it was. */
    InApp(setOf(CatalogList.Today, CatalogList.Starred)),

    /**
     * The once-a-day background job: the only request to the server allowed while the app is not open, with one to
     * ESPN for each day of a playoff round it lists (withoutRoundsNotReached). Today is not asked for: its broadcasts
     * were in an earlier day's answer, when they were tomorrow's.
     */
    Daily(setOf(CatalogList.Starred)),

    /**
     * The phone restarted, which clears every alarm, the app was updated, or exact alarms were allowed again. A
     * reminder that came due meanwhile goes off at once if its start (the game's, when it has one) has not come.
     */
    Restart(emptySet()),
}

/**
 * The reminders as the core plans them ([CoreState.reminders]): the alarms set, and what the next plan is worked out
 * from. Changed only by [reduce]; carried out by [Reminding].
 */
data class RemindersPlan(
    /**
     * The broadcasts whose alarm is set and has not gone off: the `reminders` store's `scheduled` key as read at process
     * start, then as last handed on to be written ([ReminderStep.Keep]). Null until read.
     */
    val scheduled: Set<String>? = null,
    /** Whether that key could not be read at process start: no plan is made then, and a reminder going off is shown unchecked. */
    val unreadable: Boolean = false,
    /**
     * The starred teams' broadcasts whose start is to come, as last merged from the server's answers ([keptForLater]):
     * what a plan that asks nothing, or only about later days, is made from. Kept in the snapshot ([Snapshot.starred]);
     * null until it is read in.
     */
    val known: List<ContentItem>? = null,
    /** Whether alarms may be exact, as the platform said last ([ReminderEvent.ExactAlarms]). Null until read. */
    val exact: Boolean? = null,
    /**
     * When the starred teams' week last merged into [known] was answered, so that each answer is merged once. Today's
     * list is merged at every plan instead: no answer about its day is newer.
     */
    val mergedWeek: Instant? = null,
    /** A refresh asked for and not yet worked out. */
    val pending: PendingRefresh? = null,
    /** Alarms that went off before what checks them was read, in the order they did. */
    val fired: List<ReminderEvent.Fired> = emptyList(),
)

/**
 * A refresh of the reminders waiting: for [why], the strongest asked for since the last plan, to settle [tickets];
 * [needed] once its lists have been asked for.
 */
data class PendingRefresh(val why: ReminderRefresh, val tickets: Set<Long> = emptySet(), val needed: Boolean = false)

/** What changes the reminders' plan, besides the stars, the switches, the screens attaching and the catalog's answers. */
sealed interface ReminderEvent : CoreEvent {
    /** The `reminders` store's `scheduled` key as read at process start: [scheduled], or null when it could not be read. */
    data class ScheduledRead(val scheduled: Set<String>?) : ReminderEvent

    /** Whether alarms may be exact, as the platform said at process start, and again when it allowed them. */
    data class ExactAlarms(val allowed: Boolean) : ReminderEvent

    /** Work the reminders out again for [why]. [ticket], if any, comes back in the [CoreStep.Remind] that settles it. */
    data class Asked(val why: ReminderRefresh, val ticket: Long? = null) : ReminderEvent

    /**
     * [reminder]'s alarm went off, carrying it as it was set. [ticket] as for [Asked]. One that is not exact can go off
     * before [Reminder.at]; [alarmsApart] is how long the device then makes the app wait for its next.
     */
    data class Fired(val reminder: Reminder, val ticket: Long? = null, val alarmsApart: Duration = Duration.ZERO) : ReminderEvent
}

/**
 * What a [CoreStep.Remind] carries out, in order. A write ([Keep]) comes before any [DeviceStep], and when one fails
 * the rest is not carried out, but for a reminder due ([Show]): one shown twice is better than one not shown.
 */
sealed interface ReminderStep {
    /** Write [scheduled] as the `scheduled` key, or remove the key when null. */
    data class Keep(val scheduled: Set<String>?) : ReminderStep

    /** A change to the alarms, the channel or the daily job, carried out only while every write before it kept. */
    sealed interface DeviceStep : ReminderStep

    /** Cancel the alarm of the broadcast [contentUid], if one is set. */
    data class CancelAlarm(val contentUid: String) : DeviceStep

    /** Set [reminder]'s alarm, in place of any its broadcast has: on time when [exact], else near it, as [ReminderAlarms.set] says. */
    data class SetAlarm(val reminder: Reminder, val exact: Boolean) : DeviceStep

    /** Make the reminders' notification channel, so that its settings can be changed before the first reminder. */
    data object MakeChannel : DeviceStep

    /** Keep the daily job scheduled, its first run a day from now when it is not, or stop it. */
    data class Daily(val on: Boolean) : DeviceStep

    /** Show [reminder] as a notification. */
    data class Show(val reminder: Reminder) : ReminderStep
}
