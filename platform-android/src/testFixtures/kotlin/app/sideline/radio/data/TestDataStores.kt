package app.sideline.radio.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.ReadScope
import androidx.datastore.core.Serializer
import androidx.datastore.core.Storage
import androidx.datastore.core.StorageConnection
import androidx.datastore.core.WriteScope
import androidx.datastore.core.createSingleProcessCoordinator
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesFileSerializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local-JVM [DataStore] helpers that replace the target file with [Files.move] (`REPLACE_EXISTING`).
 *
 * DataStore's `FileMoves.android.kt` falls back to `File.renameTo()` when `Build.VERSION.SDK_INT < 26`;
 * in Android local unit tests `SDK_INT` is 0, and on Windows `File.renameTo()` fails whenever the
 * destination file already exists (b/203087070).
 */
fun testPreferencesStore(
    file: File,
    scope: CoroutineScope,
    corruptionHandler: ReplaceFileCorruptionHandler<Preferences>? = null,
): DataStore<Preferences> = PreferenceDataStoreFactory.create(
    storage = TestFileStorage(PreferencesFileSerializer, file),
    corruptionHandler = corruptionHandler,
    scope = scope,
)

fun <T> testDataStore(
    serializer: Serializer<T>,
    file: File,
    scope: CoroutineScope,
    corruptionHandler: ReplaceFileCorruptionHandler<T>? = null,
): DataStore<T> = DataStoreFactory.create(
    storage = TestFileStorage(serializer, file),
    corruptionHandler = corruptionHandler,
    scope = scope,
)

private class TestFileStorage<T>(private val serializer: Serializer<T>, private val file: File) : Storage<T> {
    override fun createConnection(): StorageConnection<T> = TestFileStorageConnection(file.canonicalFile, serializer)
}

private class TestFileStorageConnection<T>(private val file: File, private val serializer: Serializer<T>) : StorageConnection<T> {
    override val coordinator = createSingleProcessCoordinator(file.path)

    private val closed = AtomicBoolean(false)
    private val transactionMutex = Mutex()

    override suspend fun <R> readScope(block: suspend ReadScope<T>.(locked: Boolean) -> R): R {
        check(!closed.get()) { "StorageConnection has already been closed." }
        val locked = transactionMutex.tryLock()
        try {
            val scope = object : ReadScope<T> {
                override suspend fun readData(): T = readFile(file)

                override fun close() = Unit
            }
            return scope.block(locked)
        } finally {
            if (locked) transactionMutex.unlock()
        }
    }

    override suspend fun writeScope(block: suspend WriteScope<T>.() -> Unit) {
        check(!closed.get()) { "StorageConnection has already been closed." }
        file.parentFile?.mkdirs()
        transactionMutex.withLock { writeThroughScratch(block) }
    }

    override fun close() {
        closed.set(true)
    }

    /** Runs [block] against a scratch file, which replaces the file when [block] returns. */
    private suspend fun writeThroughScratch(block: suspend WriteScope<T>.() -> Unit) {
        val scratch = File("${file.absolutePath}.tmp")
        try {
            scratchScope(scratch).block()
            if (scratch.exists()) {
                Files.move(scratch.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (scratch.exists()) scratch.delete()
        }
    }

    private fun scratchScope(scratch: File): WriteScope<T> = object : WriteScope<T> {
        override suspend fun readData(): T = readFile(scratch)

        override suspend fun writeData(value: T) {
            FileOutputStream(scratch).use { stream ->
                serializer.writeTo(value, stream)
                stream.fd.sync()
            }
        }

        override fun close() = Unit
    }

    private suspend fun readFile(target: File): T = if (target.exists()) {
        target.inputStream().use { stream -> serializer.readFrom(stream) }
    } else {
        serializer.defaultValue
    }
}
