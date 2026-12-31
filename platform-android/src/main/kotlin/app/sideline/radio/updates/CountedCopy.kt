package app.sideline.radio.updates

import app.sideline.radio.core.UpdateStopped
import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.UpdateFailure
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

private const val CHUNK_BYTES = 64 * 1024

/**
 * Copies the rest of this stream to [out] and gives the size and the digest of what was written there, telling [onBytes] how
 * much has been. Past [most] bytes it stops, before writing the one too many. Neither stream is closed. Throws [UpdateStopped]
 * with [UpdateFailure.Damaged] where it is too long and [UpdateFailure.NoRoom] where [out] takes no more, and an IOException
 * where this stream fails. On the calling thread, until it is cancelled.
 */
internal suspend fun InputStream.copyCounted(out: OutputStream, most: Long, onBytes: (Long) -> Unit = {}): ApkFile {
    val digest = MessageDigest.getInstance("SHA-256")
    val chunk = ByteArray(CHUNK_BYTES)
    var total = 0L
    var count = read(chunk)
    while (count >= 0) {
        currentCoroutineContext().ensureActive()
        total += count
        if (total > most) throw UpdateStopped(UpdateFailure.Damaged)
        orNoRoom { out.write(chunk, 0, count) }
        digest.update(chunk, 0, count)
        onBytes(total)
        count = read(chunk)
    }
    return ApkFile(total, digest.digest().toHexString())
}

/** [write], which fails for lack of room: what else could stop a write to the phone's own storage, the listener could not tell apart either. */
internal inline fun <T> orNoRoom(write: () -> T): T = try {
    write()
} catch (full: IOException) {
    throw UpdateStopped(UpdateFailure.NoRoom, full)
}
