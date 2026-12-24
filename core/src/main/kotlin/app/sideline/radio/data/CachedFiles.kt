package app.sideline.radio.data

import app.sideline.radio.core.Clock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

private val REFRESH_AFTER: Duration = 30.days
private val DELETE_AFTER: Duration = 60.days

/** What the name of a file still being written ends with. */
private const val PART = ".part"

/**
 * Files made on first use from something fetched, such as list thumbnails, kept in [directory] and
 * made again in place when they are old.
 *
 * Several callers can ask for one file at once (a list asks for a row's image from the row and
 * from the preloads above it), so a file is made by one caller at a time, each attempt writes a
 * temporary file of its own, and a file has its name only once it is whole. The guarantees hold
 * between callers of one instance, so a directory has one.
 *
 * A file that is there is always served, however old: what a list is about to show is never
 * deleted for its age. Both rules about age read one timestamp, the file's modified time, which
 * is when it was last made: one served after [REFRESH_AFTER] is made again in the
 * background, and one not made again for [DELETE_AFTER] is deleted at start, asked for or
 * not. A file in use reaches that only when every remake for a month failed.
 */
class CachedFiles(
    private val directory: File,
    /** Where old files are made again, on [ioDispatcher] whatever its own dispatcher. */
    private val background: CoroutineScope,
    /** What making old files again waits for, so it never competes with it. Null: nothing. */
    private val refreshAfter: Job?,
    /** What a file's age is measured against: its modified time is the file system's, so the device's time. */
    private val clock: Clock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** What the files may come to together at start: past it, those made longest ago are deleted. Null: no limit. */
    mostBytes: Long? = null,
) {
    private val swept = lazy<Unit> {
        val now = clock.now()
        // Nothing to list before the first file. One that cannot be deleted is tried next time.
        val (gone, kept) = directory.listFiles().orEmpty().partition { file ->
            // Nothing is being written yet, so a part was left by a process that died while writing it.
            file.name.endsWith(PART) || ageOf(madeAt = Instant.fromEpochMilliseconds(file.lastModified()), now = now) == Age.Abandoned
        }
        gone.forEach(File::delete)
        mostBytes?.let { most -> oldestPast(most, kept).forEach(File::delete) }
    }

    /** Names made again, or tried, in this process. */
    private val remade = HashSet<String>()

    // One at a time: each is a download and a decode, and nothing waits for them.
    private val remaking = Mutex()

    private val turns = HashMap<String, Turn>()

    /**
     * The file called [name], made first with [make] when there is none. [make] does the slow
     * part (fetching, decoding) and returns what writes the file, so a file is open only while it
     * is written. A failure fails this call and leaves nothing behind; a caller waiting for the
     * same name then makes it.
     *
     * A file there is returned at once. When it is old it is also made again with [remake], in
     * the background and at most once in this process: a failure leaves the old file in place,
     * to be tried again in the next process. With no [remake] (it may not be made again yet) an
     * old file is only returned, and made again the next time it is asked for with one.
     */
    suspend fun get(
        name: String,
        make: suspend () -> (OutputStream) -> Unit,
        remake: (suspend () -> (OutputStream) -> Unit)?,
    ): File = withContext(ioDispatcher) {
        sweep()
        val file = File(directory, name)
        if (file.exists()) remake?.let { again -> serveExisting(file, name, again) } else makeMissing(file, name, make)
        file
    }

    /** The file called [name] if it is there, however old; null while it has not been made. Waits for no one making it. */
    suspend fun kept(name: String): File? = withContext(ioDispatcher) {
        sweep()
        File(directory, name).takeIf { it.exists() }
    }

    /**
     * Deletes what has not been made again for [DELETE_AFTER], what a process that died left half
     * written, and what is past the limit on all files together. Once per instance, before [get]
     * hands out anything, so a file is never deleted after a caller was given it. Call it early to
     * keep it off the first [get]'s path.
     */
    fun sweep() {
        swept.value
    }

    /** The file [name], already there: made again in the background when it is old, once in this process. */
    private fun serveExisting(file: File, name: String, remake: suspend () -> (OutputStream) -> Unit) {
        when (ageOf(madeAt = Instant.fromEpochMilliseconds(file.lastModified()), now = clock.now())) {
            Age.Fresh -> Unit
            Age.Stale, Age.Abandoned -> if (synchronized(remade) { remade.add(name) }) remakeLater(file, remake)
        }
    }

    /** The file [name], not there: made with [make], unless a caller ahead of this one made it. */
    private suspend fun makeMissing(file: File, name: String, make: suspend () -> (OutputStream) -> Unit) {
        oneAtATime(name) { if (!file.exists()) keep(file, make()) }
    }

    private fun remakeLater(file: File, remake: suspend () -> (OutputStream) -> Unit) {
        background.launch(ioDispatcher) {
            refreshAfter?.join()
            remaking.withLock {
                try {
                    oneAtATime(file.name) { keep(file, remake()) }
                } catch (_: IOException) {
                    // Offline, or the server failed: the old file stays and is served as before.
                }
            }
        }
    }

    private fun keep(file: File, write: (OutputStream) -> Unit) {
        directory.mkdirs()
        val part = File.createTempFile(file.name, PART, directory)
        try {
            part.outputStream().use { out ->
                write(out)
                // On the disk before it is named, so not even a power cut leaves a short file named.
                out.fd.sync()
            }
            // Over the old one, if any, in one step: a reader opens either the old file or the new.
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            // Already moved when all went well; otherwise what was written goes.
            part.delete()
        }
    }

    private suspend fun <T> oneAtATime(name: String, block: suspend () -> T): T {
        val turn = synchronized(turns) { turns.getOrPut(name, ::Turn).apply { callers++ } }
        try {
            return turn.mutex.withLock { block() }
        } finally {
            synchronized(turns) { if (--turn.callers == 0) turns.remove(name) }
        }
    }

    private class Turn {
        val mutex = Mutex()
        var callers = 0
    }
}

/** What a file calls for, by how long ago it was made. */
enum class Age {
    Fresh,

    /** Served, and made again. */
    Stale,

    /** Not made again for so long that it is deleted at start. */
    Abandoned,
}

/**
 * The [Age] at [now] of a file made at [madeAt]. One that seems made after [now] (the clock was
 * set back) has no known age, so it is made again, never deleted.
 */
fun ageOf(madeAt: Instant, now: Instant): Age {
    val age = now - madeAt
    return when {
        age.isNegative() -> Age.Stale
        age <= REFRESH_AFTER -> Age.Fresh
        age <= DELETE_AFTER -> Age.Stale
        else -> Age.Abandoned
    }
}

/** The [files] made longest ago, as many as leave the others at no more than [mostBytes] together. */
private fun oldestPast(mostBytes: Long, files: List<File>): List<File> {
    var total = 0L
    return files.sortedByDescending { it.lastModified() }.dropWhile { file ->
        total += file.length()
        total <= mostBytes
    }
}
