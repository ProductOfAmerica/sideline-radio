package app.sideline.radio.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val SOON = 20.milliseconds

/** Longer than any test: a server asked once is not asked again. */
private val NEVER = 10.minutes

/** As JW Player sends a replay's, with one address, which here is relative. */
private val PLAYLIST = """
    #EXTM3U
    #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=120000,CODECS="mp4a.40.2"
    audio.m3u8
""".trimIndent()

/** Over real connections to local servers: that a start finds one open is all this is for. */
class WarmConnectionsTest {

    private val server = MockWebServer()

    /** Where the first server's playlists and redirects lead. */
    private val further = MockWebServer()
    private val player = OkHttpClient()
    private val streams = MutableStateFlow(emptySet<String>())

    @Before
    fun start() = listOf(server, further).forEach { local ->
        local.answerEach(MockResponse())
        local.start()
    }

    @After
    fun stop() = listOf(server, further).forEach(MockWebServer::close)

    @Test
    fun `a live stream starts over the connection its server was asked on, asked once for all its streams`() = keeping(live = true, WarmConnections(player, askEvery = { NEVER })) {
        streams.value = setOf(stream("one"), stream("two"))
        val asked = server.request()
        assertEquals("OPTIONS", asked.method)
        untilIdle()

        play(stream("two"))

        val started = server.request()
        assertEquals("GET", started.method)
        assertEquals(asked.connectionIndex, started.connectionIndex)
    }

    @Test
    fun `an episode starts over connections to every server its redirects lead through`() = keeping(live = false, WarmConnections(player, askEvery = { NEVER })) {
        server.answerEach(redirectTo(further.url("/audio.mp3").toString()))
        streams.value = setOf(stream("episode.mp3"))
        val asked = listOf(server.request(), further.request())
        assertEquals(listOf("HEAD", "HEAD"), asked.map { it.method })
        untilIdle(connections = 2)

        play(stream("another.mp3"))

        assertEquals(asked.map { it.connectionIndex }, listOf(server.request(), further.request()).map { it.connectionIndex })
    }

    @Test
    fun `a replay has the server its playlist names asked too, from where the playlist was in the end`() = keeping(live = false, WarmConnections(player, askEvery = { NEVER })) {
        server.answerEach(redirectTo(further.url("/moved/list.m3u8").toString()))
        further.answerEach(MockResponse(body = PLAYLIST))
        streams.value = setOf(stream("replay.m3u8"))
        assertEquals("GET", server.request().method)
        assertEquals(listOf("GET /moved/list.m3u8", "HEAD /moved/audio.m3u8"), List(2) { further.request() }.map { asked -> "${asked.method} ${asked.target}" })
    }

    @Test
    fun `a live server that answers with its endless stream is let go at once`() = keeping(live = true, WarmConnections(player, askEvery = { SOON })) {
        val endless = Buffer().write(ByteArray(size = 1024 * 1024))
        server.answerEach(MockResponse.Builder().body(endless).throttleBody(bytesPerPeriod = 1024, period = 100, TimeUnit.MILLISECONDS).build())
        streams.value = setOf(stream("one"))
        // Read to its end, the first answer alone would take over a minute.
        repeat(2) { server.request() }
    }

    @Test
    fun `a live stream's redirect is not followed, which would start it`() = keeping(live = true, WarmConnections(player, askEvery = { SOON })) {
        server.answerEach(redirectTo(further.url("/").toString()))
        streams.value = setOf(stream("one"))
        repeat(2) { server.request() }
        assertEquals(0, further.requestCount)
    }

    @Test
    fun `a server is asked again in time, over the same connection, though another cannot be reached`() = keeping(live = true, WarmConnections(player, askEvery = { SOON })) {
        val gone = further.url("/gone").toString()
        further.close()
        streams.value = setOf(gone, stream("one"))
        assertEquals(listOf(0, 0, 0), List(3) { server.request().connectionIndex })
    }

    @Test
    fun `as rows come and go, only a server new among them is asked at once`() = keeping(live = false, WarmConnections(player, askEvery = { NEVER })) {
        streams.value = setOf(stream("one"))
        assertEquals("/one", server.request().target)

        streams.value = setOf(stream("two"))
        streams.value = setOf(stream("two"), further.url("/other").toString())

        assertEquals("/other", further.request().target)
        assertNull(server.takeRequest(timeout = 200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `nothing is asked once there is nothing to start, and what comes back is asked at once`() = keeping(live = true, WarmConnections(player, askEvery = { SOON })) {
        streams.value = setOf(stream("one"))
        server.request()
        streams.value = emptySet()
        // One can be under way as they go.
        withTimeout(5.seconds) { while (server.takeRequest(timeout = 200, TimeUnit.MILLISECONDS) != null) delay(SOON) }
        assertNull(server.takeRequest(timeout = 200, TimeUnit.MILLISECONDS))

        streams.value = setOf(stream("one"))
        server.request()
    }

    @Test
    fun `another network has the connection made again at once`() {
        val connections = WarmConnections(player, askEvery = { NEVER })
        keeping(live = true, connections) {
            streams.value = setOf(stream("one"))
            val before = server.request()
            untilIdle()

            connections.networkChanged()

            assertNotEquals(before.connectionIndex, server.request().connectionIndex)
        }
    }

    @Test
    fun `the servers that hang up early are asked before they do`() {
        val every = listOf("img.leanstream.co", "dts.podtrac.com", "s3.us-east-2.amazonaws.com", "rss.art19.com", "content.production.cdn.art19.com").map { host -> withinIdleLimit("https://$host/".toHttpUrl()) }
        assertEquals(listOf(45, 45, 25, 4, 4).map { it.seconds }, every)
    }

    private fun stream(name: String): String = server.url("/$name").toString()

    /** Runs [test] while [connections] are kept to [streams]. */
    private fun keeping(live: Boolean, connections: WarmConnections, test: suspend CoroutineScope.() -> Unit) = runBlocking {
        val keeping = launch(Dispatchers.IO) { if (live) connections.keepToLive(streams) else connections.keepToOnDemand(streams) }
        test()
        keeping.cancelAndJoin()
    }

    private fun play(stream: String) = player.newCall(Request.Builder().url(stream).build()).execute().close()

    private fun MockWebServer.request(): RecordedRequest = checkNotNull(takeRequest(timeout = 5, TimeUnit.SECONDS)) { "The server was not asked" }

    /** Waits until the answers are read, which hands their [connections] back for the next requests. */
    private suspend fun untilIdle(connections: Int = 1) = withTimeout(5.seconds) { while (player.connectionPool.idleConnectionCount() < connections) delay(SOON) }

    private fun redirectTo(address: String) = MockResponse(code = 302, headers = headersOf("Location", address))

    private fun MockWebServer.answerEach(response: MockResponse) {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = response
        }
    }
}
