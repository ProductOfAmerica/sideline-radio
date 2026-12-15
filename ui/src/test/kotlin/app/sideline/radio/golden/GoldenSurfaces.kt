package app.sideline.radio.golden

import app.sideline.radio.IntentBroadcastOutcome
import app.sideline.radio.core.Catalog
import app.sideline.radio.core.CoreEvent
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.CoreStep
import app.sideline.radio.core.CoreTurn
import app.sideline.radio.core.KeptToday
import app.sideline.radio.core.Listing
import app.sideline.radio.core.ReminderEvent
import app.sideline.radio.core.Snapshot
import app.sideline.radio.core.WidgetEvent
import app.sideline.radio.core.reduce
import app.sideline.radio.core.stateAt
import app.sideline.radio.core.todayListed
import app.sideline.radio.core.widgetShown
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.Scheduled
import app.sideline.radio.data.scores.Board
import app.sideline.radio.lists.LiveDay
import app.sideline.radio.lists.SearchPage
import app.sideline.radio.lists.Searched
import app.sideline.radio.lists.Titles
import app.sideline.radio.lists.WidgetContent
import app.sideline.radio.lists.searchState
import app.sideline.radio.reminders.Reminder
import app.sideline.radio.reminders.reminders
import app.sideline.radio.resolveIntentBroadcast
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import app.sideline.radio.rules.RequestFailure
import app.sideline.radio.rules.ShownBoard
import app.sideline.radio.rules.next
import app.sideline.radio.rules.reasonFor
import app.sideline.radio.ui.drive.OnAir
import app.sideline.radio.ui.drive.drive
import app.sideline.radio.ui.live.Chosen
import app.sideline.radio.ui.live.LiveState
import app.sideline.radio.ui.live.Today
import app.sideline.radio.ui.live.Upcoming
import app.sideline.radio.ui.live.live
import app.sideline.radio.ui.teams.ChipReplays
import app.sideline.radio.ui.teams.ReplaysEvent
import app.sideline.radio.ui.teams.SchoolDay
import app.sideline.radio.ui.teams.SchoolPage
import app.sideline.radio.ui.teams.next
import app.sideline.radio.ui.teams.savedSchoolDay
import app.sideline.radio.ui.teams.schoolDay
import app.sideline.radio.ui.teams.schoolPage
import kotlin.time.Instant

// Any query the service is asked: the titles are what it answered.
private const val SEARCHED = "louisville"

private val FAILED = LoadEvent.LoadFailed(reasonFor(RequestFailure.NoConnection))

// Each surface asked for a case's list the way the app asks it today, from the content API's items to what the screen
// draws. A step that moves a surface onto other functions changes the calls here, never the expected files.

/** Live's Today, as its selector makes it from today's items in the core's catalog, with no latest episodes loaded. */
internal fun liveToday(items: List<ContentItem>, case: DayCase): Today = loaded(liveState(case.state(today = items), Chosen(LiveDay.Today, todayChip = case.chip, weekChip = null)).today)

/** Live's rows in Today's order (the listener's, on air, later, finished), as its selector makes them at [at] when the board becomes [board]. */
internal fun liveRows(items: List<ContentItem>, board: Board, at: Instant): List<Matchup> {
    val state = stateAt(at, STARRED, board = board, catalog = Catalog(today = answered(items, at)))
    val today = loaded(liveState(state, Chosen(LiveDay.Today, todayChip = null, weekChip = null)).today)
    return today.mine + today.onAir + today.later + today.finished
}

/** Live's Upcoming, as its selector makes it from the week's items in the core's catalog, at the case's moment. */
internal fun liveUpcoming(items: List<ContentItem>, case: WeekCase): Upcoming {
    val day = case.day
    val state = stateAt(day.at, day.starred, day.scores, day.board.board, Catalog(week = answered(Scheduled(items, case.listedUntil), day.at)), day.board.hold)
    return loaded(liveState(state, Chosen(LiveDay.Upcoming, todayChip = null, weekChip = day.chip)).upcoming)
}

/**
 * Search's titles once the service answered with [found], as its selector makes them: each row finds a logo in what
 * was found and in today's list, [saved], as the core's catalog holds it (answered at the case's moment).
 */
internal fun searchTitles(found: List<ContentItem>, saved: List<ContentItem>, case: DayCase): List<Matchup> {
    val searched = Searched.For(SEARCHED, Load.Loaded(found, LastRefresh.Ok), Load.Loaded(emptyList(), LastRefresh.Ok))
    val page = checkNotNull(searchState(SEARCHED, searched, case.state(today = saved), ZONE)).page as SearchPage.Results
    return ((page.titles as Titles.Asked).broadcasts as Load.Loaded).value
}

/**
 * A school's page as TeamViewModel.state draws it: today's answer made into the school's day with the school list
 * ([SCHOOL_LIST]), Live's saved list standing in when that request fails with nothing shown, and the replays of the
 * case's chip, each through the events the view model applies.
 */
internal fun teamPage(case: TeamCase): SchoolPage.Shown {
    val school = case.school
    val today = case.today.events(
        answer = { schoolDay(school.sourceUid, sources = SCHOOL_LIST, entries = school.entries, items = school.today) },
        saved = { savedSchoolDay(school.sourceUid, sources = SCHOOL_LIST, entries = school.entries, saved = SAVED) },
    ).fold<LoadEvent<SchoolDay>, Load<SchoolDay>>(Load.Loading) { load, event -> load.next(event) }
    val chip = case.day.chip
    val replays = case.replays.events(answer = { school.replays }, saved = { error("Replays have no saved copy") })
        .fold(ChipReplays(chip, Load.Loading)) { shown, event -> shown.next(ReplaysEvent.Loaded(chip, event)) }
    return schoolPage(school.sourceUid, today, replays, case.day.state(), ZONE, saved = SAVED) as SchoolPage.Shown
}

/**
 * The widget as the core's selector makes it for TonightWidget ([widgetShown]): [DAY] kept in the snapshot as answered
 * at the case's savedAt, read in by a process at the case's moment, its rows made then, and the board standing in for any
 * topic it holds no games of by those the draw before kept, each row of that draw fitting, in the snapshot that draw's
 * process wrote.
 */
internal fun widget(case: WidgetCase): WidgetContent {
    val today = case.savedAt?.let { savedAt -> KeptToday(DAY, savedAt) }
    val kept = case.drawnBefore?.let { before ->
        val turns = listOf(ReminderEvent.ExactAlarms(true), CoreEvent.SnapshotRead(Snapshot(today = today)), WidgetEvent.Placed(placed = true, fits = Int.MAX_VALUE))
            .runningFold(CoreTurn(before.state().copy(zone = ZONE))) { turn, event -> reduce(turn.state, event, before.at) }
        turns.flatMap(CoreTurn::steps).filterIsInstance<CoreStep.Persist>().last().snapshot
    }
    return checkNotNull(widgetShown(case.day.restored(kept ?: Snapshot(today = today)))) { "The stores and the snapshot are read" }
}

/** Drive mode's tiles, as its selector makes them from today's items in the core's catalog. */
internal fun driveTiles(items: List<ContentItem>, case: DayCase): OnAir = loaded(checkNotNull(drive(case.state(today = items), ZONE)) { "The stores are read" })

/**
 * What an intent for each of [INTENT_IDS] does, as MainActivity resolves it: the record fetched, or none offline, with
 * today's list as the core's catalog has it once the snapshot is read in, [DAY] kept there as answered at the case's
 * savedAt, and the board only when scores are on.
 */
internal fun intentOutcomes(case: IntentCase): List<Pair<String, IntentBroadcastOutcome>> {
    val now = case.day.at
    val saved = case.day.restored(Snapshot(today = case.savedAt?.let { savedAt -> KeptToday(DAY, savedAt) })).catalog.todayListed(now).orEmpty()
    val board = if (case.day.scores) ShownBoard(case.day.board.board, case.day.board.hold) else ShownBoard()
    return INTENT_IDS.map { contentUid ->
        val fetched = if (case.online) DAY.firstOrNull { item -> item.contentUid == contentUid } else null
        contentUid to resolveIntentBroadcast(fetched, saved, contentUid, now, board)
    }
}

/** The reminders Reminders sets from the answer to the request for the starred teams' broadcasts. */
internal fun remindersOf(case: ReminderCase): List<Reminder> {
    val starred = case.day.starred
    val answered = ofSchool(if (case.week) WEEK else DAY, *starred.toTypedArray())
    return reminders(answered, starred, case.day.at, undelivered = case.undelivered)
}

/** What Live shows of [state] with [chosen] and no latest episodes loaded. */
private fun liveState(state: CoreState, chosen: Chosen): LiveState = checkNotNull(live(state, chosen, episodes = Load.Loading, ZONE)) { "The stores are read" }

/** [this] state after [event], at its own time. */
private fun CoreState.after(event: CoreEvent): CoreState = reduce(this, event, now).state

/** What a request that has gone this far has brought, in order. */
private fun <T> Fetched.events(answer: () -> T, saved: () -> T): List<LoadEvent<T>> = when (this) {
    Fetched.Loading -> emptyList()
    Fetched.Answered -> listOf(LoadEvent.Arrived(answer()))
    Fetched.Failed -> listOf(FAILED)
    Fetched.AnsweredThenRefreshFailed -> listOf(LoadEvent.Arrived(answer()), FAILED)
    Fetched.SavedThenFailed -> listOf(LoadEvent.Saved(saved()), FAILED)
}

/** The core's state at the case's moment, with its stars, switch and board, and today's list [today] answered in its catalog. */
private fun DayCase.state(today: List<ContentItem>? = null): CoreState = stateAt(at, starred, scores, board.board, Catalog(today = today?.let { items -> answered(items, at) } ?: Listing()), board.hold)

/** As [state], in [ZONE] as a process on the phone is, with nothing in its catalog until [snapshot] is read in. */
private fun DayCase.restored(snapshot: Snapshot): CoreState = state().copy(zone = ZONE).after(CoreEvent.SnapshotRead(snapshot))

/** A list of the catalog holding [value], answered [at]. */
private fun <T> answered(value: T, at: Instant): Listing<T> = Listing(load = Load.Loaded(value, LastRefresh.Ok), asOf = at)

/** What a selector made once its list is loaded. */
private fun <T> loaded(selected: Load<T>): T = (selected as Load.Loaded).value
