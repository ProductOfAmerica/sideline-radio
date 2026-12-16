package app.sideline.radio.data.scores

import android.util.Log
import app.sideline.radio.core.ScoreStep
import app.sideline.radio.core.ScoreTransport
import app.sideline.radio.core.TransportListener
import app.sideline.radio.core.TransportSocket
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.coroutines.executeAsync
import java.io.IOException

private const val SCORES_TAG = "SidelineScores"

/** ESPN's Fastcast socket and its checkpoints over OkHttp's [client], as the core's [app.sideline.radio.core.ScoreLink] reaches them. */
class FastcastTransport(private val client: OkHttpClient, private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO) : ScoreTransport {

    override suspend fun connect(listener: TransportListener) {
        val request = try {
            socketRequest(FASTCAST_JSON.decodeFromString<Host>(get(HOST_URL)))
        } catch (failure: IOException) {
            throw IOException("host: ${failure.javaClass.simpleName}: ${failure.message}", failure)
        } catch (failure: IllegalArgumentException) {
            // Not of this shape (SerializationException is one), or a host or port no URL can hold.
            throw IOException("host reply: ${failure.message}", failure)
        }
        client.newWebSocket(request, Listener(listener))
    }

    override suspend fun checkpoint(url: String): String {
        val address = url.toHttpUrlOrNull() ?: throw IOException("not a URL: $url")
        return try {
            get(address)
        } catch (failure: IOException) {
            throw IOException("${failure.javaClass.simpleName}: ${failure.message}", failure)
        }
    }

    private suspend fun get(url: HttpUrl): String = client.newCall(Request.Builder().url(url).build()).executeAsync().use { response ->
        if (!response.isSuccessful) throw IOException("GET ${url.host}${url.encodedPath} returned ${response.code}")
        withContext(ioDispatcher) { response.body.string() }
    }

    /** Hands what [OkHttp's socket][WebSocket] does to [listener], from OkHttp's thread. */
    private class Listener(private val listener: TransportListener) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            listener.opened(Opened(webSocket))
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            listener.message(text)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            listener.ended("closed by the server: $code $reason")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            listener.ended("${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private class Opened(private val socket: WebSocket) : TransportSocket {
        override fun send(text: String) {
            socket.send(text)
        }

        override fun close() {
            socket.close(NORMAL_CLOSURE, reason = null)
        }

        override fun cancel() {
            socket.cancel()
        }
    }

    @Serializable
    private data class Host(val ip: String, val securePort: Int, val token: String)

    private companion object {
        val HOST_URL = "https://fastcast.semfs.engsvc.go.com/public/websockethost".toHttpUrl()

        // RFC 6455, 7.4.1.
        const val NORMAL_CLOSURE = 1000

        fun socketRequest(host: Host): Request = Request.Builder()
            .url(
                HttpUrl.Builder().scheme("https").host(host.ip).port(host.securePort)
                    .addPathSegments("FastcastService/pubsub/profiles/12000")
                    .addQueryParameter("TrafficManager-Token", host.token)
                    .build(),
            )
            .build()
    }
}

/** Logs what [step] does to the connection, as `adb logcat -s SidelineScores` shows it. */
fun logScoreStep(step: ScoreStep) {
    when (step) {
        is ScoreStep.Connect -> Log.i(SCORES_TAG, "connecting")

        is ScoreStep.Drop -> {
            val retryAfter = step.retryAfter
            Log.i(SCORES_TAG, if (retryAfter == null) "closed: ${step.reason}" else "connection ended, next try in ${retryAfter.inWholeMilliseconds} ms: ${step.reason}")
        }

        is ScoreStep.Lost -> Log.w(SCORES_TAG, "${step.topic} lost its place, subscribing again in ${step.delay.inWholeMilliseconds} ms: ${step.reason}")

        is ScoreStep.Send, is ScoreStep.Fetch, is ScoreStep.Cancel -> Unit
    }
}
