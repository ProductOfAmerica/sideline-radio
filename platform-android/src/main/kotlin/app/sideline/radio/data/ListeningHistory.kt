package app.sideline.radio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import app.sideline.radio.core.Resumable
import app.sideline.radio.core.resumableOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import java.io.IOException

// The stored file.

internal const val FORMAT = 1

internal const val MAX_ENTRIES = 30

// One instance per process, as DataStore requires. Kept in the files directory (files/datastore/), not
// the cache, which the system may clear.
private val Context.historyStore: DataStore<History> by dataStore(
    fileName = "listening_history.json",
    serializer = HistorySerializer,
    corruptionHandler = clearedWhenUnreadable(),
)

/** [whenUnreadable] for the history: an empty history, marked so the listener is told once. */
internal fun clearedWhenUnreadable(): ReplaceFileCorruptionHandler<History> = HistoryMarks.whenUnreadable()

/** The history file's version is its [History.format]; its reset mark, [History.reset]. */
internal object HistoryMarks : Marks<History> {
    override val empty: History = History()

    override fun resetOf(value: History): Reset = value.reset

    override fun withReset(value: History, reset: Reset): History = value.copy(reset = reset)

    override fun versioned(value: History): History = value.copy(format = FORMAT)
}

/**
 * Where the listener is in each replay and podcast episode played on this device: written by the
 * playback service, read by Continue listening and by the session when an item is played again.
 * Of live broadcasts only the one played since is kept ([LastLive]), which a play button resumes.
 * No stream address, score or result is kept.
 *
 * The writes run in [scope], which must outlive the playback service (the process's does), so that a write
 * recorded as the service is destroyed still lands.
 */
class ListeningHistory internal constructor(store: DataStore<History>, scope: CoroutineScope) {

    private val document = DataStoreDocument(store, HistoryMarks)

    /** The entries, the most recently played first. */
    val entries: Flow<List<Listened>> = document.data.map { it.entries }

    /** Whether the history could not be read and was cleared, and the listener not yet told. */
    val reset: Flow<Reset> = document.reset

    // One writer, in the order the service records: two writes launched side by side could land in
    // the other order and leave the older position.
    private val writes = Channel<(History) -> History>(Channel.UNLIMITED)

    init {
        scope.launch { writeAll() }
    }

    constructor(context: Context, scope: CoroutineScope) : this(context.historyStore, scope)

    /** Keeps [entry] in place of the item's older one. For the playback service: it returns at once. */
    fun record(entry: Listened) {
        writes.trySend { it.with(entry) }
    }

    /** Keeps [live] as what was played last, until a replay or an episode is recorded. As [record] above. */
    fun record(live: LastLive) {
        writes.trySend { it.copy(live = live) }
    }

    /**
     * Takes the item [id] out of what Continue listening lists, and so of what a play button resumes, its position kept,
     * until [putBack]: writing where it is now does not put it back. Returns at once.
     */
    fun remove(id: String) {
        writes.trySend { it.listing(id, removed = true) }
    }

    /** Lists the item [id] again where it was, after [remove]; nothing for one not removed. Returns at once. */
    fun putBack(id: String) {
        writes.trySend { it.listing(id, removed = false) }
    }

    /** What a play button can resume, as kept. Throws IOException when the phone's storage fails. */
    suspend fun resumable(): Resumable = document.data.first().let { kept -> resumableOf(kept.live, kept.entries) }

    /** The entry of the item [id], or null when it has none. */
    suspend fun entry(id: String): Listened? = document.data.first().entries.firstOrNull { it.id == id }

    /**
     * Forgets every entry and the last live broadcast. Throws IOException when the phone's storage fails. Returns the undo,
     * which puts them back beside what was recorded since ([restoring]), returns at once and may be called from anywhere.
     */
    suspend fun clear(): () -> Unit {
        var cleared = History()
        document.update { kept ->
            cleared = kept
            kept.copy(entries = emptyList(), live = null)
        }
        return { writes.trySend { it.restoring(cleared) } }
    }

    suspend fun acknowledgeReset() {
        document.acknowledgeReset()
    }

    /** Makes each change recorded, in turn. Returns only when cancelled. */
    private suspend fun writeAll() {
        for (change in writes) {
            try {
                document.update(change)
            } catch (_: IOException) {
                // The phone's storage failed. Nobody is there to tell: the service writes this
                // item's newer position at its next pause, seek or 15 seconds of play.
            }
        }
    }
}

/** The stored file. [format] names its shape, so that a later build can tell this one from its own. */
@Serializable
internal data class History(
    val format: Int = FORMAT,
    /** The most recently played first, at most [MAX_ENTRIES]. */
    val entries: List<Listened> = emptyList(),
    val reset: Reset = Reset.None,
    /** Left out while null, so that a file with no live broadcast reads as it did before this was kept. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val live: LastLive? = null,
)

// Rules.

/**
 * [this] with [entry] first, in place of its item's older entry, keeping the newest [MAX_ENTRIES]: the oldest goes. The
 * live broadcast goes too, as it is no longer what was played last. An item [Listened.removed] stays removed.
 */
internal fun History.with(entry: Listened): History {
    val kept = entry.copy(removed = entries.any { it.id == entry.id && it.removed })
    return History(entries = listOf(kept) + entries.filter { it.id != entry.id }.take(MAX_ENTRIES - 1), reset = reset)
}

/**
 * [this], what is kept since a clearing, with what was [cleared] put back: what was recorded since comes first, in place of
 * its item's cleared entry, and the newest [MAX_ENTRIES] are kept. An item [Listened.removed] as it was cleared stays
 * removed: the service writing it again did not put it back. The cleared live broadcast comes back only while nothing was
 * recorded since, as it was then played last.
 */
internal fun History.restoring(cleared: History): History {
    val since = entries.map { it.id }.toSet()
    val removed = cleared.entries.filter { it.removed }.map { it.id }.toSet()
    val recorded = entries.map { if (it.id in removed) it.copy(removed = true) else it }
    return copy(
        entries = (recorded + cleared.entries.filter { it.id !in since }).take(MAX_ENTRIES),
        live = if (entries.isEmpty()) live ?: cleared.live else live,
    )
}

/** [this] with the entry of [id], if there is one, [Listened.removed] or not, where it was. */
internal fun History.listing(id: String, removed: Boolean): History = copy(entries = entries.map { if (it.id == id) it.copy(removed = removed) else it })
