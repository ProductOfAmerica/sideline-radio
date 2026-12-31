package app.sideline.radio.data

import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import java.io.IOException

/** This body, whose reads fail once it proves longer than [mostBytes]: at the first one when it announced a longer length. */
internal fun ResponseBody.upTo(mostBytes: Long): ResponseBody {
    val announced = contentLength()
    val counted = object : ForwardingSource(source()) {
        private var total = 0L

        override fun read(sink: Buffer, byteCount: Long): Long {
            if (announced <= mostBytes) {
                val count = super.read(sink, byteCount)
                if (count > 0) total += count
                if (total <= mostBytes) return count
            }
            throw IOException("A body longer than $mostBytes bytes")
        }
    }
    return counted.buffer().asResponseBody(contentType(), announced)
}
