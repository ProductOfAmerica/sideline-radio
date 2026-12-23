package app.sideline.radio.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.sideline.radio.core.Clock
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.RemindersPlan
import app.sideline.radio.core.alarmsSet
import app.sideline.radio.data.Car
import app.sideline.radio.data.ListeningHistory
import app.sideline.radio.data.Reset
import app.sideline.radio.data.Settings
import app.sideline.radio.reminders.Reminder
import app.sideline.radio.reminders.ReminderStore
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds

sealed interface SettingsPage {
    /** The saved switches take a moment to read. Until then none is drawn, so none flips by itself. */
    data object Reading : SettingsPage

    data class Read(val liveScores: Boolean, val tipOffReminders: Boolean, val scheduledToday: Today) : SettingsPage
}

/** What "Today's reminders" shows. */
sealed interface Today {
    /** The reminders still to go off today, soonest first: none while reminders are switched off. */
    data class Listed(val reminders: List<Reminder>) : Today

    /** The phone's storage failed as the reminders' store was read at process start. */
    data object Unreadable : Today
}

/** A store whose file could not be read and was reset, which the page tells of until the listener dismisses it. */
enum class ResetStore { Settings, Reminders, Car }

/** "Clear listening history", as the row stands. Frame 8 draws no confirmation, so a tap clears at once, with an Undo after. */
enum class HistoryRow {
    Offered,
    Clearing,
    Cleared,

    /** The phone's storage failed. A tap tries again. */
    Failed,
}

internal enum class HistoryRowEvent {
    Tapped,
    Done,

    /** The clearing threw: the phone's storage failed. */
    Broke,

    /** Undo put the history back. */
    Restored,
}

/** Every change to [HistoryRow]. A tap is passed on only while the row offers one (see [SettingsViewModel.clearHistory]). */
internal fun HistoryRow.after(event: HistoryRowEvent): HistoryRow = when (this) {
    HistoryRow.Offered, HistoryRow.Failed -> when (event) {
        HistoryRowEvent.Tapped -> HistoryRow.Clearing
        HistoryRowEvent.Done, HistoryRowEvent.Broke, HistoryRowEvent.Restored -> invalid(event)
    }

    HistoryRow.Clearing -> when (event) {
        HistoryRowEvent.Done -> HistoryRow.Cleared
        HistoryRowEvent.Broke -> HistoryRow.Failed
        HistoryRowEvent.Tapped, HistoryRowEvent.Restored -> invalid(event)
    }

    HistoryRow.Cleared -> when (event) {
        HistoryRowEvent.Restored -> HistoryRow.Offered
        HistoryRowEvent.Tapped, HistoryRowEvent.Done, HistoryRowEvent.Broke -> invalid(event)
    }
}

// Each is a store the page reads or writes, or the clock it is read by; settingsEntries is the one place they come together.
@Suppress("LongParameterList")
class SettingsViewModel(
    private val settings: Settings,
    core: StateFlow<CoreState>,
    private val history: ListeningHistory,
    private val reminders: ReminderStore,
    private val car: Car,
    /** The Bluetooth audio outputs connected now, by product name. */
    outputs: Flow<Set<String>>,
    clock: Clock,
) : ViewModel() {

    private val _historyRow = MutableStateFlow(HistoryRow.Offered)
    val historyRow: StateFlow<HistoryRow> = _historyRow.asStateFlow()

    val state: StateFlow<SettingsPage> =
        combine(settings.liveScores, settings.tipOffReminders, today(core, clock)) { liveScores, tipOffReminders, today ->
            // Switched off, nothing is posted, even while the alarms are still being cancelled.
            SettingsPage.Read(liveScores, tipOffReminders, if (tipOffReminders) today else Today.Listed(emptyList()))
        }
            // Started again each time the page comes back on screen: a wait for the clock does not
            // count the time the phone slept, so a page left open overnight would show yesterday's list.
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), SettingsPage.Reading)

    /** The rows under "Drive mode" ([carRows]); null until the marked car and the outputs are read. */
    internal val cars: StateFlow<List<CarRow>?> =
        combine(car.name, outputs) { marked, connected -> carRows(marked, connected) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    /** The stores the page tells of having been reset, in the order it shows them. */
    val resets: StateFlow<List<ResetStore>> =
        combine(ResetStore.entries.map { store -> resetOf(store).map { reset -> store.takeIfReset(reset) } }) { shown -> shown.filterNotNull() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptyList())

    /** Clears the history at once, then hands [onCleared] the undo. */
    fun clearHistory(onCleared: (undo: () -> Unit) -> Unit) {
        when (_historyRow.value) {
            HistoryRow.Offered, HistoryRow.Failed -> Unit

            // A second tap that reached the page before the row was drawn again without its button.
            HistoryRow.Clearing, HistoryRow.Cleared -> return
        }
        _historyRow.update { it.after(HistoryRowEvent.Tapped) }
        viewModelScope.launch {
            val undo = try {
                history.clear()
            } catch (_: IOException) {
                _historyRow.update { it.after(HistoryRowEvent.Broke) }
                return@launch
            }
            _historyRow.update { it.after(HistoryRowEvent.Done) }
            onCleared {
                undo()
                _historyRow.update { it.after(HistoryRowEvent.Restored) }
            }
        }
    }

    fun acknowledgeReset(store: ResetStore) {
        viewModelScope.launch {
            when (store) {
                ResetStore.Settings -> settings.acknowledgeReset()
                ResetStore.Reminders -> reminders.acknowledgeReset()
                ResetStore.Car -> car.acknowledgeReset()
            }
        }
    }

    /** Marks the output [name] as the car in place of any other, or unmarks it if it is the car. */
    fun toggleCar(name: String) {
        viewModelScope.launch { car.toggle(name) }
    }

    fun setLiveScores(on: Boolean) {
        viewModelScope.launch { settings.setLiveScores(on) }
    }

    fun setTipOffReminders(on: Boolean) {
        viewModelScope.launch { settings.setTipOffReminders(on) }
    }

    private fun resetOf(store: ResetStore): Flow<Reset> = when (store) {
        ResetStore.Settings -> settings.reset
        ResetStore.Reminders -> reminders.reset
        ResetStore.Car -> car.reset
    }
}

private fun ResetStore.takeIfReset(reset: Reset): ResetStore? = when (reset) {
    Reset.None -> null
    Reset.Unacknowledged -> this
}

private fun HistoryRow.invalid(event: HistoryRowEvent): Nothing = error("Clear listening history: $event is not valid while $this")

/**
 * [scheduledToday] each time the core's plan of the reminders changes, and again each time the [clock] alone changes it:
 * nothing until what the plan is made from is read in.
 */
private fun today(core: StateFlow<CoreState>, clock: Clock): Flow<Today> = channelFlow {
    core.map { state -> state.reminders }.distinctUntilChanged().collectLatest { plan -> publishUntilChanged(plan, clock) }
}

/** Sends [plan]'s list for today, and a new one at each moment it next changes; returns when [plan] is not yet worked out. */
private suspend fun ProducerScope<Today>.publishUntilChanged(plan: RemindersPlan, clock: Clock) {
    // The reminders' store could not be read. The switches above still work.
    if (plan.unreadable) return send(Today.Unreadable)
    while (true) {
        val now = clock.now()
        val zone = clock.zone()
        val scheduled = plan.alarmsSet(now, zone) ?: return
        val today = scheduledToday(scheduled, now, zone)
        send(Today.Listed(today.reminders))
        // By the wall clock, which delay does not follow, and a millisecond past it so the wait does not end just short.
        while (clock.now() < today.changesAt) delay((today.changesAt - clock.now()) + 1.milliseconds)
    }
}
