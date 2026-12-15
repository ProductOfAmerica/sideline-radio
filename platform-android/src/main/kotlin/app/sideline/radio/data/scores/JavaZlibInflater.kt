package app.sideline.radio.data.scores

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.DataFormatException
import java.util.zip.Inflater
import java.util.zip.ZipException

/** [ZlibInflater] over java.util.zip's [Inflater]. */
object JavaZlibInflater : ZlibInflater {
    private const val BUFFER_SIZE = 8192

    override fun inflate(stream: ByteArray): ByteArray {
        // Released by end() below: Android's Inflater has no close() (android.jar 31, 36 and 37.2), only detekt's JDK has.
        @Suppress("UnclosedCloseable")
        val inflater = Inflater()
        try {
            inflater.setInput(stream)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER_SIZE)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                // Every byte read with no end found, or a preset dictionary asked for: it would make nothing more.
                if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    throw ZipException(if (inflater.needsDictionary()) "needs a preset dictionary" else "Unexpected end of ZLIB input stream")
                }
                out.write(buffer, 0, count)
            }
            return out.toByteArray()
        } catch (e: DataFormatException) {
            throw IOException(e.message, e)
        } finally {
            inflater.end()
        }
    }
}
