package app.sideline.radio.data

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.toByteString
import okio.GzipSink
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

private const val LIMIT_BYTES = 32 * 1024

class ImageClientTest {

    private val server = MockWebServer()

    @Before
    fun start() = server.start(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port = 0)

    @After
    fun stop() = server.close()

    @Test
    fun `an image up to the limit comes whole, its length announced or not`() {
        server.enqueue(MockResponse.Builder().body(zeros(LIMIT_BYTES)).build())
        server.enqueue(MockResponse.Builder().chunkedBody(zeros(LIMIT_BYTES)).build())

        assertEquals(ByteArray(LIMIT_BYTES).toByteString(), fetched())
        assertEquals(ByteArray(LIMIT_BYTES).toByteString(), fetched())
    }

    @Test
    fun `an image of no announced length fails once past the limit`() {
        server.enqueue(MockResponse.Builder().chunkedBody(zeros(LIMIT_BYTES + 1)).build())

        assertThrows(IOException::class.java) { fetched() }
    }

    @Test
    fun `an image announced as longer than the limit is not read at all`() {
        server.enqueue(MockResponse.Builder().body(zeros(LIMIT_BYTES + 1)).build())

        Buffer().use { read ->
            assertThrows(IOException::class.java) { fetch(into = read) }
            assertEquals(0L, read.size)
        }
    }

    @Test
    fun `an image is as long as it unpacks to`() {
        val packed = Buffer().also { into -> GzipSink(into).buffer().use { gzip -> gzip.write(ByteArray(LIMIT_BYTES + 1)) } }
        server.enqueue(MockResponse.Builder().addHeader(name = "Content-Encoding", value = "gzip").body(packed).build())

        assertThrows(IOException::class.java) { fetched() }
    }

    @Test(timeout = 30_000)
    fun `an image that keeps coming slowly fails when its time is up`() {
        // Three minutes of it, and never as long without a byte as the client's read timeout.
        server.enqueue(MockResponse.Builder().body(zeros(1800)).throttleBody(bytesPerPeriod = 1, period = 100, TimeUnit.MILLISECONDS).build())

        assertThrows(IOException::class.java) { fetched(within = 500.milliseconds) }
    }

    private fun fetched(within: Duration = 1.minutes): ByteString = Buffer().use { read ->
        fetch(into = read, within)
        read.snapshot()
    }

    private fun fetch(into: Buffer, within: Duration = 1.minutes) {
        val request = Request.Builder().url("http://127.0.0.1:${server.port}/logo.png").build()
        OkHttpClient().forImages(within, mostBytes = LIMIT_BYTES.toLong()).newCall(request).execute().use { into.writeAll(it.body.source()) }
    }

    private fun zeros(count: Int): Buffer = Buffer().write(ByteArray(count))
}
