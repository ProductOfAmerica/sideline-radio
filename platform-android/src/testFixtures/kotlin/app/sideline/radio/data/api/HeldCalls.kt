package app.sideline.radio.data.api

import kotlinx.coroutines.CoroutineDispatcher
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

/**
 * A [ContentApi] whose requests wait until the test answers them, one at a time and in the order it chooses. A call
 * is answered on the test's thread, so the coroutine that made it goes on on the test's dispatcher: what a screen
 * does with each answer, and with a request a newer one replaced, is seen step by step.
 */
class HeldCalls {
    /** Every call made, in the order made; a call a coroutine dropped is cancelled ([Call.isCanceled]). */
    val calls: List<Call> get() = started

    private val started = mutableListOf<Call>()

    // OkHttp names the call as it is enqueued (EventListener.callStart), then hands its runnable to the executor at once.
    private var starting: Call? = null
    private val held = mutableMapOf<Call, Runnable>()
    private val answers = mutableMapOf<Call, String>()

    private val executor = object : AbstractExecutorService() {
        override fun execute(command: Runnable) {
            held[checkNotNull(starting) { "A call reached the executor without starting" }] = command
            starting = null
        }

        override fun shutdown() = Unit

        override fun shutdownNow(): List<Runnable> = emptyList()

        override fun isShutdown() = false

        override fun isTerminated() = false

        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(Dispatcher(executor))
        .eventListener(
            object : EventListener() {
                override fun callStart(call: Call) {
                    check(starting == null) { "Two calls started without reaching the executor" }
                    started += call
                    starting = call
                }
            },
        )
        .addInterceptor(Interceptor { chain -> answered(chain) })
        .build()

    /** The API over these calls, decoding on [dispatcher]. */
    fun api(dispatcher: CoroutineDispatcher): ContentApi = ContentApi(client, "https://content.test/".toHttpUrl(), ioDispatcher = dispatcher, defaultDispatcher = dispatcher)

    /** Answers [call] with [body], on this thread. A call already cancelled is dropped by OkHttp instead. */
    fun answer(call: Call, body: String) {
        answers[call] = body
        checkNotNull(held.remove(call)) { "${call.request().url} is not waiting" }.run()
    }

    /** The one call made since the first [since] whose URL [matches]. */
    fun made(since: Int, matches: (HttpUrl) -> Boolean): Call = calls.drop(since).single { matches(it.request().url) }

    private fun answered(chain: Interceptor.Chain): Response {
        val body = checkNotNull(answers.remove(chain.call())) { "${chain.request().url} ran before it was answered" }
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }
}
