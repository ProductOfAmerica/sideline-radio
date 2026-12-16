package app.sideline.radio.data

import app.sideline.radio.core.SnapshotStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The core's snapshot in [file], which has its name only when whole: written beside it and moved over it, as CachedFiles
 * keeps a file.
 */
class SnapshotFile(private val file: File, private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO) : SnapshotStore {
    override suspend fun read(): String? = withContext(ioDispatcher) { file.takeIf(File::exists)?.readText() }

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
            } finally {
                // Already moved when all went well; otherwise what was written goes.
                part.delete()
            }
        }
    }
}
