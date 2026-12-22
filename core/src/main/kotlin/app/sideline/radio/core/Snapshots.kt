package app.sideline.radio.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.IOException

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
            for (first in jobs) runBatch(listOf(first) + queued())
        }
    }

    /** Reads the snapshot kept and posts it as [CoreEvent.SnapshotRead]: none when there is none, or it cannot be read. */
    fun restore() {
        scope.launch {
            post(CoreEvent.SnapshotRead(read()))
        }
    }

    /** Called from the [Core]'s loop only, so never twice at once. */
    fun perform(step: CoreStep.Persist) {
        jobs.trySend(Job.Write(step.snapshot))
    }

    /**
     * Writes [snapshot] in its turn, unless null, then runs [then] with whether it was written (true for none). A
     * snapshot is handed on from the [Core]'s loop only, so in the order of the steps.
     */
    fun after(snapshot: Snapshot?, then: suspend (written: Boolean) -> Unit) {
        jobs.trySend(Job.Then(snapshot, then))
    }

    /** Waits until every snapshot handed on so far is written, or could not be. */
    suspend fun written() {
        val reached = CompletableDeferred<Unit>()
        after(snapshot = null) { reached.complete(Unit) }
        reached.await()
    }

    private fun queued(): List<Job> = generateSequence { jobs.tryReceive().getOrNull() }.toList()

    private suspend fun runBatch(batch: List<Job>) {
        batch.forEachIndexed { at, job ->
            when (job) {
                is Job.Write -> runWrite(job, later = batch.drop(at + 1))
                is Job.Then -> runThen(job)
            }
        }
    }

    // A later snapshot holds all this one does, as each is the state's whole snapshot at its turn.
    private suspend fun runWrite(job: Job.Write, later: List<Job>) {
        if (later.none { next -> next.snapshot != null }) write(job.snapshot)
    }

    private suspend fun runThen(job: Job.Then) {
        job.then(job.snapshot?.let { snapshot -> write(snapshot) } ?: true)
    }

    // Null when it cannot be read: as with a snapshot that cannot be decoded (snapshotFrom).
    @Suppress("NullForError")
    private suspend fun read(): Snapshot? = try {
        store.read()?.let(::snapshotFrom)
    } catch (_: IOException) {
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
