package app.sideline.radio.data

import okhttp3.OkHttpClient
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
