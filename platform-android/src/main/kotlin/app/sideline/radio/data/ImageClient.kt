package app.sideline.radio.data

import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import java.io.IOException
import kotlin.time.Duration

/** Many times the artwork the API names, which runs to several hundred KB a piece. */
private const val MOST_IMAGE_BYTES = 8L * 1024 * 1024

/**
 * This client with limits for images, which come from any host the API names. A call fails with IOException when it is not
 * done [within] that long, reading its body included, and when its body, unpacked, is longer than [mostBytes].
 */
fun OkHttpClient.forImages(within: Duration, mostBytes: Long = MOST_IMAGE_BYTES): OkHttpClient = newBuilder()
    .callTimeout(within)
    .addInterceptor { chain ->
        val response = chain.proceed(chain.request())
        response.newBuilder().body(response.body.upTo(mostBytes)).build()
    }
    .build()

/** This body, whose reads fail once it proves longer than [mostBytes]: at the first one when it announced a longer length. */
private fun ResponseBody.upTo(mostBytes: Long): ResponseBody {
    val announced = contentLength()
    val counted = object : ForwardingSource(source()) {
        private var total = 0L

        override fun read(sink: Buffer, byteCount: Long): Long {
            if (announced <= mostBytes) {
                val count = super.read(sink, byteCount)
                if (count > 0) total += count
                if (total <= mostBytes) return count
            }
            throw IOException("An image longer than $mostBytes bytes")
        }
    }
    return counted.buffer().asResponseBody(contentType(), announced)
}
