package app.sideline.radio.data

import app.sideline.radio.core.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class ReleasesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val now = MutableStateFlow(Instant.parse("2026-12-22T18:00:00Z"))

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    @Test
    fun `a newer release is asked for once a day, and told of once`() = runTest {
        val releases = releases(backgroundScope)
        answer("""{"tag_name":"v0.7.0"}""")

        releases.askIfDue()
        now.update { it + 23.hours }
        releases.askIfDue()

        assertEquals(1, server.requestCount)
        assertEquals("0.7.0", releases.newer.first())
        assertEquals("0.7.0", releases.claimNews())
        assertNull(releases.claimNews())

        now.update { it + 1.days }
        answer("""{"tag_name":"v0.8.0"}""")
        releases.askIfDue()

        assertEquals("0.8.0", releases.claimNews())
    }

    @Test
    fun `a refusal says nothing and keeps what was heard before`() = runTest {
        val releases = releases(backgroundScope)
        answer("""{"tag_name":"v0.7.0"}""")
        releases.askIfDue()
        now.update { it + 1.days }
        server.enqueue(MockResponse.Builder().code(403).body("""{"message":"rate limit"}""").build())

        releases.askIfDue()

        assertEquals("0.7.0", releases.newer.first())
    }

    @Test
    fun `a request that got no answer is made again the next time`() = runTest {
        val releases = releases(backgroundScope)
        server.close()

        releases.askIfDue()

        assertNull(releases.newer.first())
        assertNull(releases.claimNews())
    }

    @Test
    fun `only the release's address is sent`() = runTest {
        answer("{}")

        releases(backgroundScope).askIfDue()

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/latest", request.url.encodedPath)
        assertNull(request.url.query)
    }

    private fun answer(body: String) = server.enqueue(MockResponse.Builder().body(body).build())

    private fun releases(scope: CoroutineScope) = Releases(
        testPreferencesStore(File(folder.root, "releases.preferences_pb"), scope = scope),
        OkHttpClient(),
        server.url("/latest"),
        installed = { "0.6.0" },
        clock = Clock { now.value },
        ioDispatcher = Dispatchers.IO,
    )
}
