package app.sideline.radio.data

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

private const val REFRESH_DAYS = 30
private const val DELETE_DAYS = 60
private const val DAY_MS = 24 * 60 * 60 * 1000L
private const val REFRESH_MS = REFRESH_DAYS * DAY_MS
private const val DELETE_MS = DELETE_DAYS * DAY_MS

/**
 * Files made on first use from something fetched, such as list thumbnails, kept in [dir] and
 * made again in place when they are old.
 *
 * Several callers can ask for one file at once (a list asks for a row's image from the row and
 * from the preloads above it), so a file is made by one caller at a time, each attempt writes a
 * temporary file of its own, and a file has its name only once it is whole. The guarantees hold
 * between callers of one instance, so a directory has one.
 *
 * A file that is there is always served, however old: what a list is about to show is never
 * deleted for its age. Both rules about age read one timestamp, the file's modified time, which
 * is when it was last made: one served after [REFRESH_DAYS] days is made again in the
 * background, and one not made again for [DELETE_DAYS] days is deleted at start, asked for or
 * not. A file in use reaches that only when every remake for a month failed.
 */
class CachedFiles(
    private val dir: File,
    /** Where old files are made again, on [ioDispatcher] whatever its own dispatcher. */
    private val background: CoroutineScope,
    /** What making old files again waits for, so it never competes with it. Null: nothing. */
    private val refreshAfter: Job?,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val swept = lazy<Unit> {
        val now = System.currentTimeMillis()
        // Nothing to list before the first file. One that cannot be deleted is tried next time.
        dir.listFiles()?.forEach {
            when (ageOf(it.lastModified(), now)) {
                Age.Abandoned -> it.delete()
                Age.Fresh, Age.Stale -> Unit
            }
        }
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
        val file = File(dir, name)
        if (file.exists()) {
            when (ageOf(madeAt = file.lastModified(), now = System.currentTimeMillis())) {
                Age.Fresh -> Unit
                Age.Stale, Age.Abandoned -> if (remake != null && synchronized(remade) { remade.add(name) }) remakeLater(file, remake)
            }
        } else {
            oneAtATime(name) { if (!file.exists()) keep(file, make()) }
        }
        file
    }

    /**
     * Deletes what has not been made again for [DELETE_DAYS] days. Once per instance, before
     * [get] hands out anything, so a file is never deleted after a caller was given it. Call it
     * early to keep it off the first [get]'s path.
     */
    fun sweep() {
        swept.value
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
        dir.mkdirs()
        val part = File.createTempFile(file.name, ".part", dir)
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
 * The [Age] at [now] of a file made at [madeAt], both epoch milliseconds. One that seems made
 * after [now] (the clock was set back) has no known age, so it is made again, never deleted.
 */
fun ageOf(madeAt: Long, now: Long): Age {
    val age = now - madeAt
    return when {
        age < 0 -> Age.Stale
        age <= REFRESH_MS -> Age.Fresh
        age <= DELETE_MS -> Age.Stale
        else -> Age.Abandoned
    }
}
