package app.sideline.radio.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import java.io.InputStream
import java.io.OutputStream

// Unknown keys are left for a later build's fields; defaults are written, so the file says its format.
private val HISTORY_JSON = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

internal object HistorySerializer : Serializer<History> {
    override val defaultValue: History = History()

    override suspend fun readFrom(input: InputStream): History = decodeHistory(input.readBytes())

    override suspend fun writeTo(t: History, output: OutputStream) = output.write(encodeHistory(t))
}

/** Throws [CorruptionException] for a file this build cannot read, which DataStore then replaces with an empty one. */
internal fun decodeHistory(bytes: ByteArray): History = try {
    HISTORY_JSON.decodeFromString<History>(bytes.decodeToString())
} catch (failure: SerializationException) {
    throw CorruptionException("The listening history could not be read", failure)
}

internal fun encodeHistory(history: History): ByteArray = HISTORY_JSON.encodeToString(serializer<History>(), history).encodeToByteArray()
