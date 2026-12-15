package app.sideline.radio.data

import app.sideline.radio.core.LegacyFile
import app.sideline.radio.core.SnapshotStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.time.Instant

/**
 * The core's snapshot in [file], which has its name only when whole: written beside it and moved over it, as CachedFiles
 * keeps a file. [legacyStarred] is the list of the reminders' broadcasts 0.3 kept and [legacyToday] today's list it
 * saved, each deleted once a snapshot is written, which keeps them from then on; [legacyUnread] are files 0.3 kept that
 * nothing reads now, deleted then too.
 */
class SnapshotFile(
    private val file: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val legacyStarred: File? = null,
    private val legacyToday: File? = null,
    private val legacyUnread: List<File> = emptyList(),
) : SnapshotStore {
    override suspend fun read(): String? = withContext(ioDispatcher) { file.takeIf(File::exists)?.readText() }

    override suspend fun readLegacyStarred(): String? = withContext(ioDispatcher) { legacyStarred?.takeIf(File::exists)?.readText() }

    override suspend fun readLegacyToday(): LegacyFile? = withContext(ioDispatcher) {
        // 0.3 dated the list by the file's time (ContentApi.scheduleSavedAt).
        legacyToday?.takeIf(File::exists)?.let { saved -> LegacyFile(saved.readText(), Instant.fromEpochMilliseconds(saved.lastModified())) }
    }

    override suspend fun write(text: String) {
        withContext(ioDispatcher) {
            file.parentFile?.mkdirs()
            val part = File.createTempFile(file.name, ".part", file.parentFile)
            try {
                part.outputStream().use { out ->
                    out.write(text.toByteArray())
                    // On the disk before it is named, so not even a power cut leaves a short file named.
                    out.fd.sync()
                }
                // File.renameTo does not replace a file on Windows, where the unit tests run.
                Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
                (listOfNotNull(legacyStarred, legacyToday) + legacyUnread).forEach(File::delete)
            } finally {
                // Already moved when all went well; otherwise what was written goes.
                part.delete()
            }
        }
    }
}
