package app.sideline.radio.data.scores

/** Inflates a zlib stream (RFC 1950), as Fastcast compresses its payloads. The platform gives it, since :core keeps off java.util.zip. */
fun interface ZlibInflater {
    /** The bytes [stream] holds; bytes after its end are ignored. Throws an IOException when [stream] is not a whole zlib stream. */
    fun inflate(stream: ByteArray): ByteArray
}
