package app.sideline.radio.data.scores

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.DataFormatException
import java.util.zip.Inflater
import java.util.zip.ZipException

/** [ZlibInflater] over java.util.zip's [Inflater]. */
object JavaZlibInflater : ZlibInflater {
    private const val BUFFER_BYTES = 8192

    override fun inflate(stream: ByteArray): ByteArray {
        // Released by end() below: Android's Inflater has no close() (android.jar 31, 36 and 37.2), only detekt's JDK has.
        @Suppress("UnclosedCloseable")
        val inflater = Inflater()
        try {
            inflater.setInput(stream)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER_BYTES)
            while (!inflater.finished()) {
                val count = inflater.nextChunk(buffer)
                out.write(buffer, 0, count)
            }
            return out.toByteArray()
        } catch (failure: DataFormatException) {
            throw IOException(failure.message, failure)
        } finally {
            inflater.end()
        }
    }

    /** Inflates the next bytes into [buffer] and returns how many. Throws [ZipException] when none can come. */
    private fun Inflater.nextChunk(buffer: ByteArray): Int {
        val count = inflate(buffer)
        if (count > 0) return count
        // Nothing read: every byte was used with no end found, or a preset dictionary is asked for. Either would make nothing more.
        if (needsDictionary()) throw ZipException("needs a preset dictionary")
        if (needsInput()) throw ZipException("Unexpected end of ZLIB input stream")
        return count
    }
}
