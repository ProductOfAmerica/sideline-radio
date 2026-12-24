package app.sideline.radio.playback

import app.sideline.radio.core.Clock
import app.sideline.radio.data.CachedFiles
import app.sideline.radio.data.api.ContentApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okio.Buffer
import okio.BufferedSink
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CountDownLatch

/** What becomes of an image whose server does not answer as it should. */
class CoversTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()

    @Before
    fun start() = server.start(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port = 0)

    @After
    fun stop() = server.close()

    @Test(timeout = 60_000)
    fun `an image with no end is given up on, and leaves nothing on the device`() {
        server.enqueue(MockResponse.Builder().body(Endless).removeHeader("Content-Length").build())

        assertThrows(IOException::class.java) { runBlocking { covers().file(logo()) } }

        assertEquals(emptyList<String>(), folder.root.list().orEmpty().toList())
    }

    @Test(timeout = 60_000)
    fun `a caller behind another's slow download gives up in time, and the other still gets the image`() = runTest {
        val image = byteArrayOf(1, 2, 3)
        val sendIt = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                sendIt.await()
                return MockResponse.Builder().body(Buffer().write(image)).build()
            }
        }
        val covers = covers()
        // On real time, unlike the test, whose next wait is over at once.
        val first = async(Dispatchers.IO) { runBlocking { covers.file(logo()) } }
        server.takeRequest()

        val second = runCatching { covers.file(logo()) }
        sendIt.countDown()

        assertTrue("$second", second.exceptionOrNull() is IOException)
        assertArrayEquals(image, first.await().readBytes())
    }

    private fun logo() = Artwork.Image("http://127.0.0.1:${server.port}/logo.png")

    // Neither old files nor the school list are asked for here.
    private fun covers(): Covers {
        val files = CachedFiles(folder.root, TestScope(), refreshAfter = null, clock = Clock { kotlin.time.Clock.System.now() })
        return Covers(files, OkHttpClient(), ContentApi(OkHttpClient(), "http://127.0.0.1:${server.port}/".toHttpUrl()), remakes = { false })
    }
}

/** A body that is sent for as long as anyone reads it. */
private object Endless : MockResponseBody {
    override val contentLength: Long get() = -1L

    override fun writeTo(sink: BufferedSink) {
        val piece = ByteArray(64 * 1024)
        while (true) sink.write(piece)
    }
}
