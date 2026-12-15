package app.sideline.radio.core

import app.sideline.radio.data.scores.after
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** The one place the [CoreState] changes: [event] applied at [now] in [zone], as the [Clock] read them, with the steps the [Core] hands on. */
// One flat branch for each kind of event, each a single call: split, the dispatch would only be harder to read.
@Suppress("CyclomaticComplexMethod")
fun reduce(state: CoreState, event: CoreEvent, now: Instant, zone: TimeZone = state.zone): CoreTurn {
    val at = state.copy(now = now, zone = zone)
    val turn = when (event) {
        is CoreEvent.Attached -> at.copy(hosts = at.hosts.attach(event.host)).let { attached -> attached.with(attached.catalog.attached(now, attached.hosts, attached.prefs.remindedTeams)) }.then(CoreState::handingOn)
        is CoreEvent.Detached -> CoreTurn(at.detached(event.host, event.rotating))
        is CoreEvent.StarsRead -> CoreTurn(at.copy(prefs = at.prefs.copy(stars = event.stars)))
        is CoreEvent.SwitchesRead -> CoreTurn(at.copy(prefs = at.prefs.copy(switches = event.switches)))
        is CoreEvent.PlayerChanged -> CoreTurn(at.copy(playing = at.withFacts(event.playing)).followingPlay())
        is CoreEvent.Listened -> CoreTurn(at.copy(listening = at.listening.after(event.event)).withHold(before = at.listening))
        is CoreEvent.SnapshotRead -> CoreTurn(at.restored(event.snapshot))
        is CatalogEvent -> at.with(at.catalog.after(event, now, at.hosts, at.prefs.remindedTeams))
        is SurfaceEvent -> CoreTurn(at.after(event))
        is PlayEvent -> at.after(event)
        is ReminderEvent -> CoreTurn(at.after(event))
        is ScoreEvent -> at.after(event)
        is WidgetEvent -> CoreTurn(at.after(event))
    }
    val woke = event == SurfaceEvent.Woke
    return turn.reminded(before = state, event).clocked(before = state, woke).scored(before = state, woke).widgeted(before = state, event).woken(before = state, woke)
        .persisted(before = state).remindingLast()
}

private fun CoreState.with(turn: CatalogTurn): CoreTurn = CoreTurn(copy(catalog = turn.catalog), turn.steps)

/** [next] applied to this turn's state, its steps after this turn's. */
private fun CoreTurn.then(next: (CoreState) -> CoreTurn): CoreTurn = next(state).let { turn -> CoreTurn(turn.state, steps + turn.steps) }
