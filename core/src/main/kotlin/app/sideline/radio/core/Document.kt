package app.sideline.radio.core

import app.sideline.radio.data.Reset
import kotlinx.coroutines.flow.Flow

/**
 * One of the listener's documents on this device (the stars, the switches, the car, the reminders' bookkeeping, the
 * listening history), kept under the name and keys the release that made it gave it, and read in place.
 *
 * Beside its own keys, each holds the version of its shape, written with every change, and whether it was reset. A write
 * is whole or not at all: one cut short leaves the last. One that cannot be read is replaced, in the same write, by an
 * empty one marked [Reset.Unacknowledged], which stays marked until the listener is told ([acknowledgeReset]). Each
 * throws an IOException when the storage fails.
 */
interface Document<T> {
    /** What is kept, as each write leaves it. */
    val data: Flow<T>

    /** Whether the document could not be read and was emptied, and the listener not yet told. */
    val reset: Flow<Reset>

    /** Keeps [change] of what is kept, with the version this build writes. A change that leaves it equal writes nothing. */
    suspend fun update(change: (T) -> T)

    /** The listener was told of the reset, so its mark goes. With no mark, nothing is written. */
    suspend fun acknowledgeReset()
}
