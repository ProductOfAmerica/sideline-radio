package app.sideline.radio.data.api

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import java.io.File
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Instant

/**
 * Lists the content API answered, kept on this device in [directory], each in a file of its name, to stand in until the
 * real request answers: the last podcast shows ([savedPodcastShows]).
 */
class SavedCopies(private val directory: File, private val ioDispatcher: CoroutineDispatcher) {
    /** The copy [name], or null when none was kept in the [maxAge] before [now]. */
    // Null when it cannot be read: a saved copy only stands in until the real request answers.
    @Suppress("NullForError")
    suspend fun read(name: String, maxAge: Duration, now: Instant): List<ContentItem>? = withContext(ioDispatcher) {
        val file = fileOf(name).takeIf { it.exists() } ?: return@withContext null
        if (now - Instant.fromEpochMilliseconds(file.lastModified()) > maxAge) return@withContext null
        try {
            CONTENT_JSON.decodeFromString<List<ContentItem>>(file.readText()).withoutRepeats()
        } catch (_: SerializationException) {
            // Written by an older build with other fields. The real request replaces it.
            null
        } catch (_: IOException) {
            // Gone since it was looked for (the system clears caches when storage runs low)
            // or unreadable. A saved copy only stands in until the real request answers, so
            // one that cannot be read is no copy, and no caller has to handle this.
            null
        }
    }

    /**
     * Keeps [items] as the copy [name], and says whether it did. A copy left short reads
     * back as none, in [read].
     */
    suspend fun save(name: String, items: List<ContentItem>): Boolean = withContext(ioDispatcher) {
        directory.mkdirs()
        try {
            fileOf(name).writeText(CONTENT_JSON.encodeToString(items))
            true
        } catch (_: IOException) {
            // As with reading: a copy that cannot be kept (the storage is full) must not cost
            // the listener the answer that just arrived.
            false
        }
    }

    private fun fileOf(name: String): File = File(directory, name)
}
