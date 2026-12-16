package app.sideline.radio.core

import app.sideline.radio.sync.Counter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Carries out the [Core]'s [CoreStep.Remind]s through the [ports], each in its turn among the snapshot's writes
 * ([Snapshots.after]), so one at a time and never cut short by the next. A plan's snapshot is written first and its
 * `scheduled` key next, before any alarm changes; at a write that fails the rest of the plan is not carried out, so
 * the alarms are left as the key on the device lists them, but a reminder due is shown all the same.
 */
class Reminding(private val snapshots: Snapshots, private val ports: ReminderPorts, private val scope: CoroutineScope, private val post: (CoreEvent) -> Unit) {
    private val tickets = Counter()

    /** For each ticket whose plan is carried out and not yet collected ([settle]), whether whole. */
    private val done = MutableStateFlow<Map<Long, Boolean>>(emptyMap())

    /** Reads the `scheduled` key and posts it as [ReminderEvent.ScheduledRead], or that it could not be read. */
    fun restore() {
        scope.launch { post(ReminderEvent.ScheduledRead(readScheduled())) }
    }

    /** Called from the [Core]'s loop only, so in the order of the steps. */
    fun perform(step: CoreStep.Remind) {
        snapshots.after(step.snapshot) { written -> carryOut(step, written) }
    }

    /**
     * [post]s the event [asked] makes with a new ticket, and returns once the plan that settles it is carried out: whether
     * whole, every list its refresh asked for answered and every write kept. For a receiver or a job, which Android keeps
     * alive only until it returns.
     */
    suspend fun settle(asked: (ticket: Long) -> ReminderEvent): Boolean {
        val ticket = tickets.next()
        post(asked(ticket))
        val whole = done.first { carried -> ticket in carried }.getValue(ticket)
        done.update { carried -> carried - ticket }
        return whole
    }

    /** As [settle], for a broadcast receiver: in the background, then [then], which Android keeps it alive until. */
    fun settle(then: () -> Unit, asked: (ticket: Long) -> ReminderEvent) {
        scope.launch {
            try {
                settle(asked)
            } finally {
                then()
            }
        }
    }

    private suspend fun carryOut(step: CoreStep.Remind, written: Boolean) {
        var kept = written
        for (next in step.steps) kept = carryOutStep(next, kept)
        done.update { carried -> carried + step.tickets.associateWith { step.answered && kept } }
    }

    /** Carries out [step] and says whether every write so far has held, [kept] saying so for the steps before it. */
    private suspend fun carryOutStep(step: ReminderStep, kept: Boolean): Boolean = when (step) {
        is ReminderStep.Keep -> kept && keep(step.scheduled)

        is ReminderStep.Show -> {
            ports.notices.show(step.reminder)
            kept
        }

        is ReminderStep.DeviceStep -> {
            if (kept) change(step)
            kept
        }
    }

    private fun change(step: ReminderStep.DeviceStep) {
        when (step) {
            is ReminderStep.CancelAlarm -> ports.alarms.cancel(step.contentUid)
            is ReminderStep.SetAlarm -> ports.alarms.set(step.reminder, step.exact)
            ReminderStep.MakeChannel -> ports.notices.makeChannel()
            is ReminderStep.Daily -> ports.daily.keep(step.on)
        }
    }

    // Null when it cannot be read, which ScheduledRead tells the core: no plan is made, and a reminder is shown unchecked.
    @Suppress("NullForError")
    private suspend fun readScheduled(): Set<String>? = try {
        ports.store.read()
    } catch (_: IOException) {
        null
    }

    private suspend fun keep(scheduled: Set<String>?): Boolean = try {
        ports.store.write(scheduled)
        true
    } catch (_: IOException) {
        // The storage failed: the key lists the alarms as they are, which are left so.
        false
    }
}
