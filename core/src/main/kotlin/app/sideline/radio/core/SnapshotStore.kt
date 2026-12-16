package app.sideline.radio.core

/**
 * Where the core's [Snapshot] is kept on this device. Only [Snapshots] calls it, in coroutines of the scope it is given,
 * whose dispatcher need not allow blocking calls: an implementation moves its own blocking I/O off it. No two calls
 * overlap: [read] is called once, at process start, and returns before the first [write], as the core hands on no
 * snapshot to write until the one read is in ([CoreState.snapshot]); each [write] returns before the next starts.
 *
 * Each throws an IOException when the storage fails, and [Snapshots] catches nothing else: a read that fails counts as
 * no snapshot, and a write that fails leaves the last text kept. When the scope is cancelled, a call under way is
 * cancelled with it and no other follows; a write cancelled so may have kept its text or not, but never part of it.
 */
interface SnapshotStore {
    /** The text last written whole, or null when none has been. */
    suspend fun read(): String?

    /** Keeps [text] in place of the text kept before, whole or not at all: a write cut short leaves the last one. */
    suspend fun write(text: String)
}
