package app.sideline.radio.core

import kotlin.time.Instant

/** Where the core's [Snapshot] is kept on this device, as [Snapshots] reads and writes it. Each throws an IOException when it fails. */
interface SnapshotStore {
    /** The text last written whole, or null when none has been. */
    suspend fun read(): String?

    /** Keeps [text] in place of the text kept before, whole or not at all: a write cut short leaves the last one. */
    suspend fun write(text: String)

    /**
     * The list of the starred teams' broadcasts 0.3 kept beside the reminders, which the snapshot keeps from then on
     * ([Snapshot.starred]), as 0.3 wrote it: null when there is none. Read only when no snapshot is kept.
     */
    suspend fun readLegacyStarred(): String? = null

    /**
     * Today's list 0.3 saved for its cold starts and widget, which the snapshot keeps from then on ([Snapshot.today]),
     * as 0.3 wrote it and when: null when there is none. Read only when no snapshot is kept.
     */
    suspend fun readLegacyToday(): LegacyFile? = null
}

/** A file 0.3 kept, its [text] as 0.3 wrote it, last written at [writtenAt]. */
data class LegacyFile(val text: String, val writtenAt: Instant)
