package app.sideline.radio.rules

import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.liveAndUpcoming
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.time.Instant

class RequestFailureTest {

    private val server = MockWebServer()
    private val now = Instant.parse("2026-12-06T22:17:00Z")
    private val chicago = TimeZone.of("America/Chicago")

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.close()

    @Test
    fun `each kind of failure is told in its own plain words, never the technical message`() {
        // As Android fails a name lookup with no network (the tester's screenshot l10).
        val offline = OkHttpClient.Builder()
            .dns { host -> throw UnknownHostException("Unable to resolve host \"$host\": No address associated with hostname") }
            .build()
        val api = ContentApi(OkHttpClient(), server.url("/"))
        server.enqueue(MockResponse.Builder().code(503).build())
        server.enqueue(MockResponse.Builder().body("""[{"contentUid":"x","type":"av","publishDate":"tomorrow"}]""").build())

        val table = listOf(
            failureOf(ContentApi(offline, server.url("/"))) to "No internet connection",
            failureOf(api) to "The service is not answering right now",
            failureOf(api) to "The service sent something this app cannot read",
            SocketTimeoutException("timeout") to "The service is not answering right now",
            ConnectException("Failed to connect to /10.0.2.2:443") to "The service is not answering right now",
        )

        for ((failure, words) in table) assertEquals("$failure", words, reasonFor(requestFailure(failure)))
    }

    /** What [api] throws when asked for today's schedule. */
    private fun failureOf(api: ContentApi): IOException = assertThrows(IOException::class.java) { runBlocking { api.liveAndUpcoming(now, chicago) } }
}
