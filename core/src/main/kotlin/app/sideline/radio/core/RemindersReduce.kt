package app.sideline.radio.core

import app.sideline.radio.reminders.Reminder
import app.sideline.radio.reminders.keptForLater
import app.sideline.radio.reminders.reminders
import app.sideline.radio.reminders.scheduledReminders
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** [event] recorded in the reminders' plan. What it leads to is worked out after, in [reminded]. */
internal fun CoreState.after(event: ReminderEvent): CoreState = when (event) {
    // Only the first read counts: the plan has written the key since.
    is ReminderEvent.ScheduledRead -> if (reminders.scheduled != null || reminders.unreadable) this else copy(reminders = reminders.copy(scheduled = event.scheduled, unreadable = event.scheduled == null))

    is ReminderEvent.ExactAlarms -> copy(reminders = reminders.copy(exact = event.allowed))

    is ReminderEvent.Asked -> copy(reminders = reminders.asked(event.why, event.ticket))

    is ReminderEvent.Fired -> copy(reminders = reminders.copy(fired = reminders.fired + event))
}

/**
 * The reminders whose alarm is set and has not gone off, as their broadcasts were known when they were set, at [now]
 * in [zone]: for the settings page. Null until what they are read from is read in.
 */
fun RemindersPlan.alarmsSet(now: Instant, zone: TimeZone): List<Reminder>? {
    val scheduledAlarms = scheduled ?: return null
    return known?.let { items -> scheduledReminders(items, scheduledAlarms, now, zone) }
}

/**
 * [this] turn with the reminders worked out as far as [event], applied to [before], lets them be: a refresh asked for
 * in the app as a screen attaches, or as the teams or the switch change while one is; the alarms that went off
 * checked; and a refresh waiting carried on, its lists asked for, and its plan made once they are answered. What it
 * hands on is one [CoreStep.Remind], last of the turn's steps ([remindingLast]).
 */
internal fun CoreTurn.reminded(before: CoreState, event: CoreEvent): CoreTurn {
    val screen = Host.Screen in state.hosts
    val changed = state.choices.stars != before.choices.stars || state.choices.switches?.tipOffReminders != before.choices.switches?.tipOffReminders
    val inApp = (event is CoreEvent.Attached && event.host == Host.Screen) || (screen && changed)
    val asked = if (inApp) state.copy(reminders = state.reminders.asked(ReminderRefresh.InApp, ticket = null)) else state
    val fired = asked.checkFired()
    val refreshed = fired.state.refreshing()
    val steps = fired.steps + refreshed.steps
    val tickets = fired.tickets + refreshed.tickets
    val remind = if (steps.isEmpty() && tickets.isEmpty()) emptyList() else listOf(CoreStep.Remind(steps, tickets, refreshed.answered))
    return CoreTurn(refreshed.state, this.steps + refreshed.fetches + remind)
}

/** [this] turn with its [CoreStep.Remind] last, keeping the snapshot of the turn's [CoreStep.Persist] in its place, so that it is written before the plan is carried out. */
internal fun CoreTurn.remindingLast(): CoreTurn {
    val remind = steps.filterIsInstance<CoreStep.Remind>().singleOrNull() ?: return this
    val persist = steps.filterIsInstance<CoreStep.Persist>().singleOrNull()
    return CoreTurn(state, steps - setOfNotNull(remind, persist) + remind.copy(snapshot = persist?.snapshot))
}

/** What [reminded] works out: the state after, the catalog's requests, and what the [CoreStep.Remind] carries. */
private data class Reminded(
    val state: CoreState,
    val fetches: List<CoreStep> = emptyList(),
    val steps: List<ReminderStep> = emptyList(),
    val tickets: Set<Long> = emptySet(),
    val answered: Boolean = true,
)

/** With a refresh for [why] asked, which waits with any asked before it: the stronger of the two, its lists asked for again. */
private fun RemindersPlan.asked(why: ReminderRefresh, ticket: Long?): RemindersPlan {
    val tickets = setOfNotNull(ticket)
    val waiting = pending ?: return copy(pending = PendingRefresh(why, tickets))
    // The lists of each reason hold those of the ones after it: the app's, the daily job's, a restart's.
    val stronger = if (why.lists.containsAll(waiting.why.lists)) why else waiting.why
    // Asked again, for the teams as they are now: what is fresh or under way for them asks nothing more.
    return copy(pending = PendingRefresh(stronger, waiting.tickets + tickets))
}

/**
 * The alarms that went off, each checked and its broadcast unlisted: shown only if it was listed (else it went off
 * already, and a refresh that raced it set it again) and its team is still starred with the switch on. One that went
 * off early is set again instead, and stays listed, if it can still come before the start. When the `scheduled` key
 * could not be read, each is shown unchecked: one shown twice is better than one not shown.
 */
private fun CoreState.checkFired(): Reminded {
    val plan = reminders
    val went = plan.fired
    val tickets = went.mapNotNullTo(mutableSetOf(), ReminderEvent.Fired::ticket)
    val scheduled = plan.scheduled
    return when {
        went.isEmpty() -> Reminded(this)

        plan.unreadable -> Reminded(copy(reminders = plan.copy(fired = emptyList())), steps = went.map { fired -> ReminderStep.Show(fired.reminder) }, tickets = tickets)

        scheduled == null || choices.stars == null || choices.switches == null -> Reminded(this)

        else -> {
            val (listed, steps) = went.fold(scheduled to emptyList<ReminderStep>()) { (listed, steps), fired ->
                val (left, next) = checked(fired, listed)
                left to steps + next
            }
            Reminded(copy(reminders = plan.copy(scheduled = listed, fired = emptyList())), steps = steps, tickets = tickets)
        }
    }
}

/** What is left of the [listed] broadcasts once [fired] is checked, and the steps that takes: see [checkFired]. */
private fun CoreState.checked(fired: ReminderEvent.Fired, listed: Set<String>): Pair<Set<String>, List<ReminderStep>> {
    val reminder = fired.reminder
    val wanted = reminder.contentUid in listed && reminder.sourceUids.any(choices.remindedTeams::contains)
    val comesAgain = now < reminder.at && now + fired.alarmsApart <= reminder.startsAt
    if (wanted && comesAgain) return listed to listOf(ReminderStep.SetAlarm(reminder, exact = reminders.exact == true))
    val left = listed - reminder.contentUid
    return left to listOfNotNull(ReminderStep.Keep(left), ReminderStep.Show(reminder).takeIf { wanted })
}

/**
 * The refresh waiting carried on, once what a plan is made from is read in: stopped at once when there is nothing to
 * remind of, which asks nothing; else its lists needed, and its plan made once none of them has a request under way.
 * A list that waits for a host counts as answered: the plan is made from what is known, as when a request fails.
 */
private fun CoreState.refreshing(): Reminded {
    val waiting = reminders.pending ?: return Reminded(this)
    val readIn = choices.stars != null && choices.switches != null && reminders.known != null && reminders.exact != null && (reminders.scheduled != null || reminders.unreadable)
    val teams = choices.remindedTeams
    return when {
        !readIn -> Reminded(this)

        // Without the alarms set, none can be cancelled or kept: the plan is left as it was, for the next process to read again.
        reminders.unreadable -> Reminded(copy(reminders = reminders.copy(pending = null)), tickets = waiting.tickets, answered = false)

        teams.isEmpty() -> stopped(waiting)

        waiting.needed -> if (waiting.why.lists.any { list -> catalog[list].asking.underWay }) Reminded(this) else planned(waiting)

        else -> {
            val asked = askedForLists(waiting, teams)
            val next = asked.state.refreshing()
            next.copy(fetches = asked.fetches + next.fetches)
        }
    }
}

/** This state marked as having asked for the lists of [waiting]'s reason, each needed for [teams], with the requests that makes. */
private fun CoreState.askedForLists(waiting: PendingRefresh, teams: List<String>): Reminded = waiting.why.lists.fold(Reminded(copy(reminders = reminders.copy(pending = waiting.copy(needed = true))))) { done, list ->
    val turn = done.state.catalog.after(CatalogEvent.Needed(list), now, hosts, teams)
    done.copy(state = done.state.copy(catalog = turn.catalog), fetches = done.fetches + turn.steps)
}

/**
 * The plan made at the state's time: the reminders of what is known with the catalog's answers merged in, each
 * listed and written before any alarm changes, the dropped ones' alarms cancelled, every one's set again, the
 * channel made and the daily job kept. A reminder still listed that came due and never went off is kept until its
 * start ([reminders]'s undelivered).
 */
private fun CoreState.planned(waiting: PendingRefresh): Reminded {
    val before = reminders.scheduled.orEmpty()
    val teams = choices.remindedTeams.toSet()
    val items = knownWithAnswers()
    val plannedReminders = reminders(items, teams, now, zone, undelivered = before)
    val listed = plannedReminders.mapTo(LinkedHashSet()) { it.contentUid }
    val exact = reminders.exact == true
    val steps = listOf(ReminderStep.Keep(listed)) + (before - listed).map(ReminderStep::CancelAlarm) + plannedReminders.map { reminder -> ReminderStep.SetAlarm(reminder, exact) } +
        listOf(ReminderStep.MakeChannel, ReminderStep.Daily(on = true))
    val answered = waiting.why.lists.all { list -> catalog[list].load.let { load -> load is Load.Loaded && load.lastRefresh == LastRefresh.Ok } }
    val plan = reminders.copy(scheduled = listed, known = keptForLater(items, teams, now, zone), mergedWeek = catalog.starred.asOf, pending = null)
    return Reminded(copy(reminders = plan), steps = steps, tickets = waiting.tickets, answered = answered)
}

/** Nothing to remind of: the key removed before any alarm is cancelled, every alarm cancelled, nothing kept, the daily job stopped. */
private fun CoreState.stopped(waiting: PendingRefresh): Reminded {
    val before = reminders.scheduled.orEmpty()
    val steps = listOf(ReminderStep.Keep(null)) + before.map(ReminderStep::CancelAlarm) + ReminderStep.Daily(on = false)
    // Nothing merged either, so that the answers in the catalog are merged again when reminders are next wanted.
    val plan = reminders.copy(scheduled = emptySet(), known = emptyList(), mergedWeek = null, pending = null)
    return Reminded(copy(reminders = plan), steps = steps, tickets = waiting.tickets)
}
