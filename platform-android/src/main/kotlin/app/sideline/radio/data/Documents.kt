package app.sideline.radio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.properties.ReadOnlyProperty

// Present only while a reset is unacknowledged. No document may use this name, or VERSION's, for a key of its own.
private val UNACKNOWLEDGED_RESET = booleanPreferencesKey("unacknowledged_reset")

// Absent from a document 0.3 wrote, which is at version 1; written with every change from this build on.
private val VERSION = intPreferencesKey("version")

// Each Preferences document's keys are still the ones 0.3 wrote. A build that changes one document's keys gives it a
// number of its own.
private const val PREFERENCES_VERSION = 1

// The listener's documents as DataStore keeps them. DataStore writes a file whole or not at all: to a file beside it,
// synced, then moved over it in one step (its FileStorage, with Files.move's ATOMIC_MOVE from API 26, this app's
// minimum).

/** How one kind of stored value holds what every document holds beside its own keys: its version and its reset mark. */
internal interface Marks<T> {
    /** A document with nothing in it. */
    val empty: T

    fun resetOf(value: T): Reset

    fun withReset(value: T, reset: Reset): T

    /** [value] with the version of its shape this build writes. */
    fun versioned(value: T): T
}

/**
 * Replaces a file DataStore cannot parse with an empty document marked [Reset.Unacknowledged], and with its version. Any
 * other read error is not caught. The mark is part of the replacement, so it is saved in the same write and survives the
 * app being closed. DataStore can drop this value unused when a second read finds the file sound, so making it must
 * have no side effect.
 */
internal fun <T> Marks<T>.whenUnreadable(): ReplaceFileCorruptionHandler<T> = ReplaceFileCorruptionHandler { versioned(withReset(empty, Reset.None.after(ResetEvent.Emptied))) }

/**
 * One of the listener's documents on this device (the stars, the switches, the car, the reminders' bookkeeping, the
 * listening history) in [store], kept under the name and keys the release that made it gave it, and read in place.
 *
 * Beside its own keys, each holds the version of its shape, written with every change, and whether it was reset. A write
 * is whole or not at all: one cut short leaves the last. One that cannot be read is replaced, in the same write, by an
 * empty one marked [Reset.Unacknowledged], which stays marked until the listener is told ([acknowledgeReset]). Reading
 * or writing it throws an IOException when the storage fails. The store's corruption handler is [marks]'
 * [whenUnreadable], given where the store is made.
 *
 * Callers are the stores of each document (favorites, settings, car, reminders, history), from any coroutine: DataStore
 * serializes the writes and reads on its own dispatcher, so no caller needs a lock. [update] suspends until the write
 * lands; cancelling the caller before then may leave the write done or not, never half done. [data] and [reset] never
 * complete, and a read that fails ends the flow with the IOException.
 */
internal class DataStoreDocument<T>(private val store: DataStore<T>, private val marks: Marks<T>) {
    /** What is kept, as each write leaves it. */
    val data: Flow<T> = store.data

    /** Whether the document could not be read and was emptied, and the listener not yet told. */
    val reset: Flow<Reset> = store.data.map(marks::resetOf)

    /** Keeps [change] of what is kept, with the version this build writes. A change that leaves it equal writes nothing. */
    suspend fun update(change: (T) -> T) {
        // DataStore writes nothing for an equal value; the version alone is not a change.
        store.updateData { kept -> change(kept).let { next -> if (next == kept) kept else marks.versioned(next) } }
    }

    /** The listener was told of the reset, so its mark goes. With no mark, nothing is written. */
    suspend fun acknowledgeReset() {
        update { kept -> marks.withReset(kept, marks.resetOf(kept).after(ResetEvent.Acknowledged)) }
    }
}

/** The Preferences documents: `favorites`, `settings`, `car` and `reminders`, each a file of its own in files/datastore/. */
internal object PreferencesMarks : Marks<Preferences> {
    override val empty: Preferences = emptyPreferences()

    override fun resetOf(value: Preferences): Reset = if (UNACKNOWLEDGED_RESET in value) Reset.Unacknowledged else Reset.None

    override fun withReset(value: Preferences, reset: Reset): Preferences = value.toMutablePreferences().apply {
        when (reset) {
            Reset.None -> remove(UNACKNOWLEDGED_RESET)
            Reset.Unacknowledged -> this[UNACKNOWLEDGED_RESET] = true
        }
    }

    override fun versioned(value: Preferences): Preferences = value.toMutablePreferences().apply { this[VERSION] = PREFERENCES_VERSION }
}

/** [whenUnreadable] for a Preferences document. */
fun emptiedWhenUnreadable(): ReplaceFileCorruptionHandler<Preferences> = PreferencesMarks.whenUnreadable()

/**
 * The listener's Preferences document [name], kept in files/datastore/ under that name, for a top-level delegate: one
 * instance per process, as DataStore requires. One that cannot be read is replaced as [emptiedWhenUnreadable] says.
 */
internal fun listenerPreferences(name: String): ReadOnlyProperty<Context, DataStore<Preferences>> = preferencesDataStore(name = name, corruptionHandler = emptiedWhenUnreadable())

internal fun DataStore<Preferences>.asDocument(): DataStoreDocument<Preferences> = DataStoreDocument(this, PreferencesMarks)

/** Changes the document as DataStore's `edit` changes a store. */
internal suspend fun DataStoreDocument<Preferences>.edit(change: (MutablePreferences) -> Unit) {
    update { preferences -> preferences.toMutablePreferences().apply(change) }
}
