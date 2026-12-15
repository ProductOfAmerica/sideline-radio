package app.sideline.radio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import app.sideline.radio.core.Document
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.IOException

// The stored file.

internal const val FORMAT = 1

internal const val KEPT = 30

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
 * Nothing about a live broadcast is kept, nor any stream address, score or result.
 */
class ListeningHistory internal constructor(store: DataStore<History>, ioDispatcher: CoroutineDispatcher = Dispatchers.IO) {

    private val document: Document<History> = DataStoreDocument(store, HistoryMarks)

    /** The entries, the most recently played first. */
    val entries: Flow<List<Listened>> = document.data.map { it.entries }

    /** Whether the history could not be read and was cleared, and the listener not yet told. */
    val reset: Flow<Reset> = document.reset

    // One writer, in the order the service records: two writes launched side by side could land in
    // the other order and leave the older position.
    private val writes = Channel<Listened>(Channel.UNLIMITED)

    init {
        // Its own scope, so a write recorded as the service is destroyed still lands.
        CoroutineScope(SupervisorJob() + ioDispatcher).launch {
            for (entry in writes) {
                try {
                    document.update { it.with(entry) }
                } catch (_: IOException) {
                    // The phone's storage failed. Nobody is there to tell: the service writes this
                    // item's newer position at its next pause, seek or 15 seconds of play.
                }
            }
        }
    }

    constructor(context: Context, ioDispatcher: CoroutineDispatcher = Dispatchers.IO) : this(context.historyStore, ioDispatcher)

    /** Keeps [entry] in place of the item's older one. For the playback service: it returns at once. */
    fun record(entry: Listened) {
        writes.trySend(entry)
    }

    /** The entry of the item [id], or null when it has none. */
    suspend fun entry(id: String): Listened? = document.data.first().entries.firstOrNull { it.id == id }

    /** Forgets every entry. Throws IOException when the phone's storage fails. */
    suspend fun clear() {
        document.update { it.copy(entries = emptyList()) }
    }

    suspend fun acknowledgeReset() {
        document.acknowledgeReset()
    }
}

/** The stored file. [format] names its shape, so that a later build can tell this one from its own. */
@Serializable
internal data class History(
    val format: Int = FORMAT,
    /** The most recently played first, at most [KEPT]. */
    val entries: List<Listened> = emptyList(),
    val reset: Reset = Reset.None,
)

// Rules.

/** [this] with [entry] first, in place of its item's older entry, keeping the newest [KEPT]: the oldest goes. */
internal fun History.with(entry: Listened): History = History(
    entries = listOf(entry) + entries.filter { it.id != entry.id }.take(KEPT - 1),
    reset = reset,
)
