package app.sideline.radio.core

import app.sideline.radio.core.CatalogEvent.StarredFetched
import app.sideline.radio.core.CatalogEvent.TodayFetched
import app.sideline.radio.core.CoreEvent.Attached
import app.sideline.radio.core.CoreEvent.SnapshotRead
import app.sideline.radio.core.CoreEvent.StarsRead
import app.sideline.radio.core.CoreEvent.SwitchesRead
import app.sideline.radio.core.ReminderEvent.Asked
import app.sideline.radio.core.ReminderEvent.ExactAlarms
import app.sideline.radio.core.ReminderEvent.Fired
import app.sideline.radio.core.ReminderEvent.ScheduledRead
import app.sideline.radio.core.ReminderStep.CancelAlarm
import app.sideline.radio.core.ReminderStep.Daily
import app.sideline.radio.core.ReminderStep.Keep
import app.sideline.radio.core.ReminderStep.MakeChannel
import app.sideline.radio.core.ReminderStep.SetAlarm
import app.sideline.radio.core.ReminderStep.Show
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.DateInfo
import app.sideline.radio.data.api.Game
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.api.Source
import app.sideline.radio.reminders.Reminder
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * The rules of the reminders (RemindersReduce.kt, and how a refresh comes about), each against the reducer's
 * events and the steps it hands on. The days are in UTC, the state's zone.
 */
class RemindersPlanTest {

    private val monday = at("2026-12-14T15:00:00Z")
    private val teamA = "oas-1"
    private val teamB = "oas-2"

    /** A's game at 20:00, its window open from 19:00: reminded of at 19:50. */
    private val aTonight = broadcast(id = "a-tonight", team = teamA, opens = "2026-12-14T19:00:00Z", game = "2026-12-14T20:00:00Z")

    /** B's broadcast at 22:00, with no game: reminded of at 21:50. */
    private val bTonight = broadcast(id = "b-tonight", team = teamB, opens = "2026-12-14T22:00:00Z")
    private val aWednesday = broadcast(id = "a-wednesday", team = teamA, opens = "2026-12-16T18:00:00Z")
    private val bThursday = broadcast(id = "b-thursday", team = teamB, opens = "2026-12-17T18:00:00Z")
    private val aSaturday = broadcast(id = "a-saturday", team = teamA, opens = "2026-12-19T18:00:00Z")

    private val start = CoreState(now = monday)

    private val CoreTurn.remind: CoreStep.Remind get() = steps.filterIsInstance<CoreStep.Remind>().single()

    private val CoreTurn.fetches: List<CoreStep.FetchList> get() = steps.filterIsInstance<CoreStep.FetchList>()

    /** The alarms the plan sets, by broadcast, with when each goes off. */
    private val CoreStep.Remind.alarms: List<Pair<String, Instant>> get() = steps.filterIsInstance<SetAlarm>().map { set -> set.reminder.contentUid to set.reminder.at }

    private val CoreStep.Remind.cancelled: List<String> get() = steps.filterIsInstance<CancelAlarm>().map(CancelAlarm::contentUid)

    // How a refresh comes about (2.6).

    @Test
    fun `a refresh in the app comes as a screen attaches, and as the teams or the switch change while one is`() {
        val ready = ready()
        assertEquals(listOf(CatalogList.Today, CatalogList.Starred), ready.after(Attached(Host.Screen)).fetches.map(CoreStep.FetchList::list))
        val answered = ready.then(Attached(Host.Screen), TodayFetched(1, LoadEvent.Arrived(emptyList())), StarredFetched(2, LoadEvent.Arrived(week(listOf(teamA, teamB)))))
        assertEquals(listOf(CoreStep.FetchList(CatalogList.Starred, 3, revalidate = false, teams = listOf(teamA))), answered.after(StarsRead(setOf(teamA))).fetches)
        assertEquals("the switch off stops them, asking nothing", listOf(Keep(null), Daily(on = false)), answered.after(SwitchesRead(Switches(scores = true, tipOffReminders = false))).remind.steps)
        assertEquals("the scores switch is not theirs", emptyList<CoreStep>(), answered.after(SwitchesRead(Switches(scores = false, tipOffReminders = true))).steps)
        val gone = answered.then(CoreEvent.Detached(Host.Screen))
        assertEquals("with no screen attached", emptyList<CoreStep>(), gone.after(StarsRead(setOf(teamA))).steps)
    }

    @Test
    fun `nothing to remind of asks nothing, and stops them, the key removed before each alarm is cancelled, nothing kept, the daily job stopped`() {
        for (state in listOf(ready(stars = emptySet(), scheduled = setOf("a-tonight")), ready(tipOff = false, scheduled = setOf("a-tonight")))) {
            val stopped = state.after(Attached(Host.Screen))
            assertEquals(emptyList<CoreStep.FetchList>(), stopped.fetches)
            assertEquals(listOf(Keep(null), CancelAlarm("a-tonight"), Daily(on = false)), stopped.remind.steps)
            assertEquals(emptyList<ContentItem>(), stopped.remind.snapshot?.starred ?: stopped.state.snapshot?.starred)
        }
    }

    @Test
    fun `a plan waits for the stores, the snapshot and the alarm grant to be read, then is made`() {
        val reads: List<CoreEvent> = listOf(StarsRead(setOf(teamA)), SwitchesRead(Switches(scores = true, tipOffReminders = true)), SnapshotRead(Snapshot(starred = listOf(aTonight))), ScheduledRead(emptySet()), ExactAlarms(allowed = true))
        for (last in reads) {
            val waiting = start.then(*(reads - last).toTypedArray()).after(Asked(ReminderRefresh.Restart, ticket = 4))
            assertEquals("without $last", emptyList<CoreStep>(), waiting.steps)
            val made = waiting.state.after(last).remind
            assertEquals("once $last", setOf(4L), made.tickets)
            assertEquals(listOf("a-tonight" to at("2026-12-14T19:50:00Z")), made.alarms)
        }
    }

    // The rules of 5.8, in its order.

    @Test
    fun `one request a day in the background, the daily job asks for the starred teams' week only, once, and keeps itself scheduled`() {
        val job = ready().then(Attached(Host.DailyJob))
        val asked = job.after(Asked(ReminderRefresh.Daily, ticket = 1))
        assertEquals(listOf(CoreStep.FetchList(CatalogList.Starred, 1, revalidate = false, teams = listOf(teamA, teamB))), asked.steps)
        for (answer in listOf<LoadEvent<StarredWeek>>(LoadEvent.Arrived(week(listOf(teamA, teamB), aWednesday)), LoadEvent.LoadFailed("No internet connection"))) {
            val planned = asked.state.after(StarredFetched(1, answer))
            assertEquals("$answer: no more requests", emptyList<CoreStep.FetchList>(), planned.fetches)
            assertEquals(setOf(1L), planned.remind.tickets)
            assertEquals(answer is LoadEvent.Arrived, planned.remind.answered)
            assertEquals(Daily(on = true), planned.remind.steps.last())
        }
    }

    @Test
    fun `today is asked for in the app, never by the daily job or a restart`() {
        val ready = ready()
        assertTrue(CatalogList.Today in ready.after(Attached(Host.Screen)).fetches.map(CoreStep.FetchList::list))
        val inBackground = ready.then(Attached(Host.DailyJob), Attached(Host.GameTime))
        assertEquals(listOf(CatalogList.Starred), inBackground.after(Asked(ReminderRefresh.Daily)).fetches.map(CoreStep.FetchList::list))
        assertEquals(emptyList<CoreStep.FetchList>(), inBackground.after(Asked(ReminderRefresh.Restart)).fetches)
        val shown = ready.then(Attached(Host.Screen), TodayFetched(1, LoadEvent.Arrived(emptyList())), StarredFetched(2, LoadEvent.Arrived(week(listOf(teamA, teamB)))))
        val later = shown.now.plus(2.hours)
        assertEquals("nor by the daily job while a screen is attached", listOf(CatalogList.Starred), shown.after(Asked(ReminderRefresh.Daily), later).fetches.map(CoreStep.FetchList::list))
    }

    @Test
    fun `a restart asks nothing and sets every alarm again from what is known, one due meanwhile at once if its start has not come`() {
        // The phone was off at 19:50, A's reminder; back at 19:55, before its game at 20:00.
        val back = ready(now = at("2026-12-14T19:55:00Z"), scheduled = setOf("a-tonight", "a-wednesday"), known = listOf(aTonight, aWednesday))
        val restarted = restart(back)
        assertEquals(emptyList<CoreStep.FetchList>(), restarted.fetches)
        assertEquals(listOf("a-tonight" to at("2026-12-14T19:50:00Z"), "a-wednesday" to at("2026-12-16T17:50:00Z")), restarted.remind.alarms)
    }

    @Test
    fun `writes come before alarm changes, the snapshot, then the key, then the alarms cancelled and set`() {
        val tonight = ready(scheduled = setOf("b-tonight"), known = listOf(bTonight)).then(StarsRead(setOf(teamA)))
        val planned = tonight.after(Attached(Host.Screen)).state.then(TodayFetched(1, LoadEvent.Arrived(listOf(aTonight, bTonight)))).after(StarredFetched(2, LoadEvent.Arrived(week(listOf(teamA)))))
        assertEquals(listOf(Keep(setOf("a-tonight")), CancelAlarm("b-tonight")), planned.remind.steps.take(2))
        assertEquals(listOf("a-tonight" to at("2026-12-14T19:50:00Z")), planned.remind.alarms)
        assertTrue("the plan last of the turn", planned.steps.last() is CoreStep.Remind)
        assertEquals("the snapshot written with it, and not apart", emptyList<CoreStep>(), planned.steps.filterIsInstance<CoreStep.Persist>())
        assertEquals(listOf(aTonight), planned.remind.snapshot?.starred)
    }

    @Test
    fun `answers can arrive out of order, only the latest request's is merged, and an answer stands only for its teams' broadcasts in its stretch`() {
        val moved = aWednesday.copy(publishDate = at("2026-12-16T21:00:00Z"))
        val asked = ready(stars = setOf(teamA)).then(Attached(Host.Screen), TodayFetched(1, LoadEvent.Arrived(emptyList())))
        // B starred while the first request for the week was under way: the second replaces it.
        val replaced = asked.then(StarsRead(setOf(teamA, teamB)))
        val newer = replaced.after(StarredFetched(3, LoadEvent.Arrived(week(listOf(teamA, teamB), moved, bThursday))))
        val older = newer.state.after(StarredFetched(2, LoadEvent.Arrived(week(listOf(teamA), aWednesday))))
        assertEquals(emptyList<CoreStep>(), older.steps)
        assertEquals(listOf(moved, bThursday), restart(older.state).state.reminders.known)
        // An answer about A alone, as the daily job had when only A was starred, leaves B's broadcasts known.
        val aloneAnswered = ready(known = listOf(aWednesday, bThursday)).let { state -> state.copy(catalog = state.catalog.copy(starred = Listing(Load.Loaded(week(listOf(teamA), moved), lastRefresh = app.sideline.radio.rules.LastRefresh.Ok), asOf = monday))) }
        assertEquals(listOf(moved, bThursday), restart(aloneAnswered).state.reminders.known)
    }

    @Test
    fun `a cut week keeps what was known from its cut on`() {
        val cutAt = at("2026-12-18T00:00:00Z")
        val known = ready(stars = setOf(teamA), known = listOf(aWednesday, aSaturday)).then(Attached(Host.DailyJob), Asked(ReminderRefresh.Daily))
        val planned = known.after(StarredFetched(1, LoadEvent.Arrived(week(listOf(teamA), cut = cutAt))))
        assertEquals("Wednesday, before the cut, is not in the answer; Saturday is past it", listOf("a-saturday"), planned.remind.alarms.map { it.first })
        assertEquals(listOf(aSaturday), planned.state.reminders.known)
    }

    @Test
    fun `a broadcast opening after the week asked for is not known, whichever answer holds it, and a new week drops one known before`() {
        val years = broadcast(id = "a-years", team = teamA, opens = "2031-12-16T18:00:00Z")
        val yearsLater = years.copy(contentUid = "a-years-later")
        val asked = ready(stars = setOf(teamA), known = listOf(years, aSaturday)).then(Attached(Host.Screen), TodayFetched(1, LoadEvent.Arrived(listOf(aTonight, yearsLater))))
        val failed = asked.after(StarredFetched(2, LoadEvent.LoadFailed("No internet connection")))
        assertEquals("today's answer adds none", listOf(aTonight, years, aSaturday), failed.state.reminders.known)
        val answered = asked.after(StarredFetched(2, LoadEvent.Arrived(week(listOf(teamA), aWednesday, aSaturday, yearsLater))))
        assertEquals(listOf(aWednesday, aSaturday, aTonight), answered.state.reminders.known)
        assertEquals(listOf("a-tonight", "a-wednesday", "a-saturday"), answered.remind.alarms.map { it.first })
        assertEquals("nor from today's answer merged again", listOf(aTonight, aWednesday, aSaturday), restart(answered.state).state.reminders.known)
    }

    @Test
    fun `the teams go into the request sorted, and the filtered week leaves today's list and the whole week as they were`() {
        val asked = ready(stars = setOf("oas-2", "oas-10", "oas-1")).then(Attached(Host.DailyJob)).after(Asked(ReminderRefresh.Daily))
        assertEquals(listOf("oas-1", "oas-10", "oas-2"), asked.fetches.single().teams)
        val answered = asked.state.then(StarredFetched(1, LoadEvent.Arrived(week(listOf("oas-1", "oas-10", "oas-2"), aWednesday))))
        assertEquals(asked.state.catalog.today, answered.catalog.today)
        assertEquals(asked.state.catalog.week, answered.catalog.week)
    }

    @Test
    fun `a reminder is checked again when it goes off, shown once, and only while its team is starred and the switch on`() {
        val reminder = Reminder("a-tonight", at = at("2026-12-14T19:50:00Z"), startsAt = at("2026-12-14T20:00:00Z"), title = "a-tonight", sport = null, sourceUids = listOf(teamA))
        val set = ready(now = at("2026-12-14T19:50:00Z"), scheduled = setOf("a-tonight", "b-tonight"))
        val went = set.after(Fired(reminder, ticket = 9))
        assertEquals(listOf(Keep(setOf("b-tonight")), Show(reminder)), went.remind.steps)
        assertEquals(setOf(9L), went.remind.tickets)
        assertEquals("gone off already", listOf(Keep(setOf("b-tonight"))), went.state.after(Fired(reminder)).remind.steps)
        assertEquals("switch off", listOf(Keep(setOf("b-tonight"))), set.then(SwitchesRead(Switches(scores = true, tipOffReminders = false))).after(Fired(reminder)).remind.steps)
        assertEquals("unstarred", listOf(Keep(setOf("b-tonight"))), set.then(StarsRead(setOf(teamB))).after(Fired(reminder)).remind.steps)
        val unread = CoreState(now = set.now).after(Fired(reminder))
        assertEquals("waits for the key and the stars", emptyList<CoreStep>(), unread.steps)
        assertEquals(listOf(Keep(setOf("b-tonight")), Show(reminder)), unread.state.then(StarsRead(setOf(teamA)), SwitchesRead(Switches(scores = true, tipOffReminders = true))).after(ScheduledRead(setOf("a-tonight", "b-tonight"))).remind.steps)
        assertEquals("the key unreadable: shown, unchecked", listOf(Show(reminder)), CoreState(now = set.now).then(ScheduledRead(null)).after(Fired(reminder)).remind.steps)
    }

    @Test
    fun `an alarm that went off early is set again and stays listed, unless its next would come after the start`() {
        val reminder = Reminder("a-tonight", at = at("2026-12-14T19:50:00Z"), startsAt = at("2026-12-14T20:00:00Z"), title = "a-tonight", sport = null, sourceUids = listOf(teamA))
        val set = ready(now = at("2026-12-14T19:00:00Z"), scheduled = setOf("a-tonight", "b-tonight"), exact = false)
        val shown = listOf(Keep(setOf("b-tonight")), Show(reminder))

        val early = set.after(Fired(reminder, ticket = 9))
        assertEquals(listOf(SetAlarm(reminder, exact = false)), early.remind.steps)
        assertEquals(setOf(9L), early.remind.tickets)
        assertEquals("on time after all", shown, early.state.after(Fired(reminder), at = reminder.at).remind.steps)
        assertEquals("one an hour", listOf(SetAlarm(reminder, exact = false)), set.after(Fired(reminder, alarmsApart = 1.hours)).remind.steps)
        assertEquals("one an hour, a minute later", shown, set.after(Fired(reminder, alarmsApart = 1.hours), at = at("2026-12-14T19:01:00Z")).remind.steps)
        assertEquals("unstarred", listOf(Keep(setOf("b-tonight"))), set.then(StarsRead(setOf(teamB))).after(Fired(reminder)).remind.steps)
    }

    @Test
    fun `an alarm is found again by its broadcast alone, a changed copy sets it again in place, a dropped one cancels it by that id`() {
        val set = ready(stars = setOf(teamA), scheduled = setOf("a-tonight"), known = listOf(aTonight)).then(Attached(Host.Screen))
        val renamed = set.then(StarredFetched(2, LoadEvent.Arrived(week(listOf(teamA))))).after(TodayFetched(1, LoadEvent.Arrived(listOf(aTonight.copy(title = "Renamed")))))
        assertEquals(emptyList<String>(), renamed.remind.cancelled)
        assertEquals("Renamed", renamed.remind.steps.filterIsInstance<SetAlarm>().single().reminder.title)
        val dropped = set.then(StarredFetched(2, LoadEvent.Arrived(week(listOf(teamA))))).after(TodayFetched(1, LoadEvent.Arrived(emptyList())))
        assertEquals(listOf("a-tonight"), dropped.remind.cancelled)
    }

    @Test
    fun `the reminder is for the start the row shows, the game's, not the window's, and none for a game with no time`() {
        val untimed = aWednesday.copy(contentUid = "a-untimed", game = Game(dateInfo = DateInfo(tbd = true)))
        val planned = restart(ready(stars = setOf(teamA), known = listOf(aTonight, untimed)))
        val reminder = planned.remind.steps.filterIsInstance<SetAlarm>().single().reminder
        assertEquals("a-tonight", reminder.contentUid)
        assertEquals(at("2026-12-14T20:00:00Z"), reminder.startsAt)
        assertEquals(at("2026-12-14T19:50:00Z"), reminder.at)
    }

    @Test
    fun `a reminder listed and never delivered is kept until its game starts, though its window has opened`() {
        val known = listOf(aTonight)
        val pregame = restart(ready(now = at("2026-12-14T19:59:59Z"), stars = setOf(teamA), scheduled = setOf("a-tonight"), known = known))
        assertEquals(listOf("a-tonight" to at("2026-12-14T19:50:00Z")), pregame.remind.alarms)
        val started = restart(ready(now = at("2026-12-14T20:00:00Z"), stars = setOf(teamA), scheduled = setOf("a-tonight"), known = known))
        assertEquals(listOf(Keep(emptySet()), CancelAlarm("a-tonight")), started.remind.steps.take(2))
        assertEquals(emptyList<Pair<String, Instant>>(), started.remind.alarms)
    }

    @Test
    fun `the broadcasts kept for later include those already open whose game is to come`() {
        val open = restart(ready(now = at("2026-12-14T19:30:00Z"), stars = setOf(teamA), known = listOf(aTonight)))
        assertEquals(listOf(aTonight), open.state.reminders.known)
        val answered = ready(now = at("2026-12-14T19:30:00Z"), stars = setOf(teamA)).then(Attached(Host.Screen), TodayFetched(1, LoadEvent.Arrived(listOf(aTonight))))
        assertEquals("and are kept on this device", listOf(aTonight), answered.after(StarredFetched(2, LoadEvent.Arrived(week(listOf(teamA)))), answered.now).remind.snapshot?.starred)
        assertEquals(emptyList<ContentItem>(), restart(ready(now = at("2026-12-14T20:00:00Z"), stars = setOf(teamA), known = listOf(aTonight))).state.reminders.known)
    }

    @Test
    fun `the channel is made at every plan, even one with no reminder, and not when they stop`() {
        val none = restart(ready())
        assertEquals(listOf(Keep(emptySet()), MakeChannel, Daily(on = true)), none.remind.steps)
        assertFalse(MakeChannel in restart(ready(stars = emptySet())).remind.steps)
    }

    @Test
    fun `without exact alarms allowed each is set inexact, and once they are a restart sets them exact`() {
        val refused = restart(ready(stars = setOf(teamA), known = listOf(aTonight), exact = false))
        assertEquals(listOf(false), refused.remind.steps.filterIsInstance<SetAlarm>().map(SetAlarm::exact))
        val allowed = restart(refused.state.then(ExactAlarms(allowed = true)))
        assertEquals(listOf(true), allowed.remind.steps.filterIsInstance<SetAlarm>().map(SetAlarm::exact))
    }

    @Test
    fun `a refresh asked while one waits joins it, one plan settles both, and quick changes of the teams make one request each`() {
        val waiting = ready().then(Attached(Host.Screen), Attached(Host.DailyJob))
        val joined = waiting.then(Asked(ReminderRefresh.Daily, ticket = 1), Asked(ReminderRefresh.Restart, ticket = 2))
        assertEquals(ReminderRefresh.InApp, joined.reminders.pending?.why)
        val planned = joined.then(TodayFetched(1, LoadEvent.Arrived(emptyList()))).after(StarredFetched(2, LoadEvent.Arrived(week(listOf(teamA, teamB)))))
        assertEquals(setOf(1L, 2L), planned.remind.tickets)
        assertNull(planned.state.reminders.pending)
        val quick = waiting.after(StarsRead(setOf(teamA)))
        assertEquals(listOf(CoreStep.FetchList(CatalogList.Starred, 3, revalidate = false, teams = listOf(teamA))), quick.fetches)
    }

    private fun at(text: String): Instant = Instant.parse(text)

    private fun broadcast(id: String, team: String, opens: String, game: String? = null, title: String = id) = ContentItem(
        contentUid = id,
        type = "av",
        title = title,
        publishDate = at(opens),
        expireDate = at(opens).plus(4.hours),
        isLive = true,
        sources = listOf(Source(sourceUid = team, name = team)),
        game = game?.let { start -> Game(dateInfo = DateInfo(startDateTime = at(start))) },
    )

    /** A state at [now] with all a plan is made from read in, and nothing asked. */
    private fun ready(
        now: Instant = monday,
        stars: Set<String> = setOf(teamA, teamB),
        tipOff: Boolean = true,
        scheduled: Set<String> = emptySet(),
        known: List<ContentItem> = emptyList(),
        exact: Boolean = true,
    ): CoreState = CoreState(now = now).then(StarsRead(stars), SwitchesRead(Switches(scores = true, tipOffReminders = tipOff)), SnapshotRead(Snapshot(starred = known)), ScheduledRead(scheduled), ExactAlarms(exact))

    private fun CoreState.after(event: CoreEvent, at: Instant = now): CoreTurn = reduce(this, event, at)

    private fun CoreState.then(vararg events: CoreEvent): CoreState = events.fold(this) { state, event -> state.after(event).state }

    /** The week of [teams] as asked on Monday, holding [items], cut at [cut] or whole. */
    private fun week(teams: List<String>, vararg items: ContentItem, cut: Instant? = null) = starredWeek(monday, zone = start.zone, teams, Scheduled(items.toList(), listedUntil = cut))

    /** [state] after a restart asked at [now]: a plan made from what is known, with no request. */
    private fun restart(state: CoreState, now: Instant = state.now): CoreTurn = state.after(Asked(ReminderRefresh.Restart), now)
}
