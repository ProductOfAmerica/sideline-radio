package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.IOException

// As 0.3 read its lists of broadcasts.
private val LEGACY = Json { ignoreUnknownKeys = true }

/**
 * Reads the [Snapshot] kept in [store] into the [Core] at process start, and carries out the core's
 * [CoreStep.Persist]s, in [scope]. One write at a time, in the order handed on; of the snapshots handed on while one is
 * written, only the latest is written next. What must follow a write, the reminders' plans ([after]), waits its turn
 * among them, so that no older snapshot is written after a newer one.
 */
class Snapshots(private val store: SnapshotStore, private val scope: CoroutineScope, private val post: (CoreEvent) -> Unit) {
    private val jobs = Channel<Job>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (first in jobs) {
                val batch = mutableListOf(first)
                while (true) batch += jobs.tryReceive().getOrNull() ?: break
                batch.forEachIndexed { at, job ->
                    when (job) {
                        // A later snapshot holds all this one does, as each is the state's whole snapshot at its turn.
                        is Job.Write -> if (batch.drop(at + 1).none { later -> later.snapshot != null }) write(job.snapshot)

                        is Job.Then -> job.then(job.snapshot?.let { snapshot -> write(snapshot) } ?: true)
                    }
                }
            }
        }
    }

    /**
     * Reads the snapshot kept and posts it as [CoreEvent.SnapshotRead]: none when there is none, or it cannot be read.
     * When there is none, what 0.3 kept is read in its place, if any: the starred teams' broadcasts
     * ([SnapshotStore.readLegacyStarred]) and today's list as of when 0.3 saved it ([SnapshotStore.readLegacyToday]).
     */
    fun restore() {
        scope.launch {
            post(CoreEvent.SnapshotRead(read() ?: legacy()))
        }
    }

    /** Called from the [Core]'s loop only, so never twice at once. */
    fun perform(step: CoreStep.Persist) {
        jobs.trySend(Job.Write(step.snapshot))
    }

    /**
     * Writes [snapshot] in its turn, unless null, then runs [then] with whether it was written (true for none). Called
     * from the [Core]'s loop only, so in the order of the steps.
     */
    fun after(snapshot: Snapshot?, then: suspend (written: Boolean) -> Unit) {
        jobs.trySend(Job.Then(snapshot, then))
    }

    // Null when it cannot be read: as with a snapshot that cannot be decoded (snapshotFrom).
    @Suppress("NullForError")
    private suspend fun read(): Snapshot? = try {
        store.read()?.let(::snapshotFrom)
    } catch (_: IOException) {
        null
    }

    private suspend fun legacy(): Snapshot? {
        val starred = legacyStarred()
        val today = legacyToday()
        return if (starred == null && today == null) null else Snapshot(today = today, starred = starred.orEmpty())
    }

    // Null when it cannot be read or decoded: the next answer to the starred teams' week makes the list again.
    @Suppress("NullForError")
    private suspend fun legacyStarred(): List<ContentItem>? = try {
        store.readLegacyStarred()?.let { text -> LEGACY.decodeFromString<List<ContentItem>>(text) }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        // A SerializationException is one: a file cut short, or not the shape 0.3 wrote.
        null
    }

    // Null when it cannot be read or decoded: the next answer to today's list makes the list again.
    @Suppress("NullForError")
    private suspend fun legacyToday(): KeptToday? = try {
        store.readLegacyToday()?.let { saved -> KeptToday(LEGACY.decodeFromString<List<ContentItem>>(saved.text), savedAt = saved.writtenAt) }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        // A SerializationException is one: a file cut short, or not the shape 0.3 wrote.
        null
    }

    private suspend fun write(snapshot: Snapshot): Boolean = try {
        store.write(snapshotText(snapshot))
        true
    } catch (_: IOException) {
        // The storage is full, or the file cannot be replaced: the last snapshot written stays, and the next is tried in its turn.
        false
    }

    private sealed interface Job {
        val snapshot: Snapshot?

        data class Write(override val snapshot: Snapshot) : Job

        class Then(override val snapshot: Snapshot?, val then: suspend (Boolean) -> Unit) : Job
    }
}
