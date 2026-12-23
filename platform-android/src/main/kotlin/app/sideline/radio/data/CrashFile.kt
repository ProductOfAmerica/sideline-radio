package app.sideline.radio.data

import app.sideline.radio.core.Clock
import app.sideline.radio.rules.Crash
import app.sideline.radio.rules.cutForLink
import app.sideline.radio.rules.readCrash
import app.sideline.radio.rules.written
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * The last crash, kept in the file [place] names until it is reported. [place] is asked for once, on the thread that first
 * reads or writes.
 */
class CrashFile(place: () -> File, private val ioDispatcher: CoroutineDispatcher) {
    private val file by lazy(place)

    /** Writes on the calling thread: the process ends right after. A write that fails keeps nothing. */
    // The app is already going down, with nobody to tell.
    @Suppress("SwallowedException")
    fun keep(crash: Crash) {
        try {
            file.writeText(crash.written())
        } catch (unwritten: IOException) {
            return
        }
    }

    /** The crash not yet reported, or null. */
    // Null when it cannot be read: there is then nothing to report.
    @Suppress("NullForError", "SwallowedException")
    suspend fun last(): Crash? = withContext(ioDispatcher) {
        try {
            file.takeIf(File::exists)?.readText()?.let(::readCrash)
        } catch (unread: IOException) {
            null
        }
    }

    /** Forgets the crash, once reported. */
    suspend fun forget() {
        withContext(ioDispatcher) { file.delete() }
    }
}

/**
 * Keeps each uncaught exception in [crashes], as a crash of the build [version] names, then hands it to [next], which was
 * the handler before: Android's, which ends the process. Nothing is sent.
 */
class CrashKeeper(private val crashes: CrashFile, private val version: () -> String, private val clock: Clock, private val next: Thread.UncaughtExceptionHandler?) :
    Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, error: Throwable) {
        try {
            crashes.keep(Crash(version(), clock.now(), cutForLink(error.stackTraceToString())))
        } finally {
            next?.uncaughtException(thread, error)
        }
    }
}
