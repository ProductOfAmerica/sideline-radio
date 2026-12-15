package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SnapshotsTest {

    private val at = Instant.parse("2026-12-14T18:00:00Z")

    @Test
    fun `the snapshot kept is read in, or none when there is none or it cannot be read`() = runTest {
        val kept = snapshot("kept")
        val stores = listOf(Store(snapshotText(kept)), Store(), Store("{"), Store(snapshotText(kept), IOException("unreadable")))
        val read = stores.map { store ->
            val posted = mutableListOf<CoreEvent>()
            Snapshots(store, backgroundScope, posted::add).restore()
            runCurrent()
            posted
        }
        assertEquals(listOf(kept, null, null, null).map { snapshot -> listOf(CoreEvent.SnapshotRead(snapshot)) }, read)
    }

    @Test
    fun `with no snapshot kept, the starred teams' broadcasts the last release kept are read in its place, if they can be read`() = runTest {
        val item = ContentItem(contentUid = "a-tonight", type = "av", publishDate = at, isLive = true)
        val legacy = Json.encodeToString(listOf(item))
        val kept = snapshot("kept")
        val stores = listOf(Store(legacy = legacy), Store(snapshotText(kept), legacy = legacy), Store("{", legacy = legacy), Store(legacy = "[{"))
        val read = stores.map { store ->
            val posted = mutableListOf<CoreEvent>()
            Snapshots(store, backgroundScope, posted::add).restore()
            runCurrent()
            posted.single()
        }
        assertEquals(listOf(Snapshot(starred = listOf(item)), kept, Snapshot(starred = listOf(item)), null).map(CoreEvent::SnapshotRead), read)
    }

    @Test
    fun `what follows a write waits its turn among them, told whether its snapshot was written, and a snapshot of its own replaces those before`() = runTest {
        val store = Store()
        val first = CompletableDeferred<Unit>()
        store.writes += first
        val snapshots = Snapshots(store, backgroundScope) { }
        val told = mutableListOf<String>()
        snapshots.perform(CoreStep.Persist(snapshot("first")))
        runCurrent()
        snapshots.perform(CoreStep.Persist(snapshot("second")))
        snapshots.after(snapshot("third")) { written -> told += "third $written" }
        snapshots.after(null) { written -> told += "none $written" }
        runCurrent()
        assertEquals(emptyList<String>(), told)
        first.complete(Unit)
        runCurrent()
        assertEquals(listOf("first", "third").map { id -> snapshotText(snapshot(id)) }, store.written)
        assertEquals(listOf("third true", "none true"), told)
        store.failures += IOException("No space left on device")
        snapshots.after(snapshot("fourth")) { written -> told += "fourth $written" }
        runCurrent()
        assertEquals("fourth false", told.last())
    }

    @Test
    fun `one write at a time, and of those handed on while one is written only the latest`() = runTest {
        val store = Store()
        val first = CompletableDeferred<Unit>()
        store.writes += first
        val snapshots = Snapshots(store, backgroundScope) { }
        snapshots.perform(CoreStep.Persist(snapshot("first")))
        runCurrent()
        snapshots.perform(CoreStep.Persist(snapshot("second")))
        snapshots.perform(CoreStep.Persist(snapshot("third")))
        runCurrent()
        assertEquals(emptyList<String>(), store.written)
        first.complete(Unit)
        runCurrent()
        assertEquals(listOf("first", "third").map { id -> snapshotText(snapshot(id)) }, store.written)
    }

    @Test
    fun `a write that fails leaves the next to be written`() = runTest {
        val store = Store()
        store.failures += IOException("No space left on device")
        val snapshots = Snapshots(store, backgroundScope) { }
        snapshots.perform(CoreStep.Persist(snapshot("first")))
        runCurrent()
        snapshots.perform(CoreStep.Persist(snapshot("second")))
        runCurrent()
        assertEquals(listOf(snapshotText(snapshot("second"))), store.written)
    }

    private fun snapshot(id: String) = Snapshot(KeptToday(listOf(ContentItem(contentUid = id, type = "av", publishDate = at)), at))

    /** Gives [text] to be read, or throws [unreadable], and [legacy] as 0.3's starred list, and keeps each text written. */
    private class Store(private val text: String? = null, private val unreadable: IOException? = null, private val legacy: String? = null) : SnapshotStore {
        val written = mutableListOf<String>()

        /** Each write in turn waits for the next of these, while there is one. */
        val writes = ArrayDeque<CompletableDeferred<Unit>>()

        /** Each write in turn fails with the next of these, while there is one. */
        val failures = ArrayDeque<IOException>()

        override suspend fun read(): String? = unreadable?.let { throw it } ?: text

        override suspend fun readLegacyStarred(): String? = legacy

        override suspend fun write(text: String) {
            writes.removeFirstOrNull()?.await()
            failures.removeFirstOrNull()?.let { throw it }
            written += text
        }
    }
}
