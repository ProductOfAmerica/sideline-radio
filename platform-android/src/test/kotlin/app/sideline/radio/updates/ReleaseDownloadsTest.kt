package app.sideline.radio.updates

import app.sideline.radio.core.UpdateStopped
import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.UpdateFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** An APK's way from a server standing in for GitHub into the app's own file. */
class ReleaseDownloadsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val plainServer = MockWebServer()

    private val apk = Random(seed = 7).nextBytes(300_000)
    private val expected = ApkFile(apk.size.toLong(), sha256(apk))
    private val place by lazy { File(folder.root, "update/SidelineRadio.apk") }

    @Before
    fun start() {
        listOf(server, plainServer).forEach { each -> each.start(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port = 0) }
    }

    @After
    fun stop() {
        listOf(server, plainServer).forEach(MockWebServer::close)
    }

    @Test
    fun `the release's APK comes whole from an address made of its version`() {
        server.enqueue(answering(apk))
        val told = mutableListOf<Long>()

        fetch(told::add)

        assertArrayEquals(apk, place.readBytes())
        val request = server.takeRequest()
        assertEquals("GET /releases/download/v0.7.0/SidelineRadio-0.7.0.apk", "${request.method} ${request.url.encodedPath}")
        assertEquals("identity", request.headers["Accept-Encoding"])
        assertEquals("told how much has come, up to all of it", expected.bytes, told.last())
        assertEquals(told.sorted(), told)
    }

    @Test
    fun `GitHub's redirect to where the file is kept is followed`() {
        server.enqueue(redirectingTo(plainServer.url("/asset?token=1")))
        plainServer.enqueue(answering(apk))

        fetch()

        assertArrayEquals(apk, place.readBytes())
    }

    @Test
    fun `a redirect from HTTPS to HTTP is not followed`() {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("127.0.0.1").build()
        val trusting = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(trusting.sslSocketFactory(), trusting.trustManager).build()
        MockWebServer().use { secure ->
            secure.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory())
            secure.start(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port = 0)
            val releases = addressOf(secure, scheme = "https")
            secure.enqueue(answering(apk))
            runBlocking { downloads(releases, client).fetch("0.7.0", expected) {} }
            assertTrue("the certificate is trusted", place.delete())

            secure.enqueue(redirectingTo(plainServer.url("/asset")))
            plainServer.enqueue(answering(apk))
            assertEquals(UpdateFailure.Unreachable, stopped { downloads(releases, client).fetch("0.7.0", expected) {} })
        }
        assertEquals("nothing is asked for in the clear", 0, plainServer.requestCount)
        assertFalse(place.exists())
    }

    @Test
    fun `one changed byte is damage, and no file is left`() {
        server.enqueue(answering(apk.copyOf().also { bytes -> bytes[bytes.size / 2] = (bytes[bytes.size / 2] + 1).toByte() }))

        assertEquals(UpdateFailure.Damaged, stopped { fetch() })
        assertFalse(place.exists())
    }

    @Test
    fun `a file shorter than GitHub says is damage, and no file is left`() {
        server.enqueue(answering(apk.copyOf(apk.size - 1)))
        assertEquals(UpdateFailure.Damaged, stopped { fetch() })

        server.enqueue(answering(ByteArray(0)))
        assertEquals(UpdateFailure.Damaged, stopped { fetch() })
        assertFalse(place.exists())
    }

    @Test
    fun `a file longer than GitHub says is damage, though it begins as it should`() {
        server.enqueue(answering(apk + 0))
        assertEquals(UpdateFailure.Damaged, stopped { fetch() })

        server.enqueue(MockResponse.Builder().chunkedBody(Buffer().write(apk + 0)).build())
        assertEquals(UpdateFailure.Damaged, stopped { fetch() })
        assertFalse(place.exists())
    }

    @Test
    fun `an oversized answer is read no further than the size GitHub gave`() {
        val told = mutableListOf<Long>()
        server.enqueue(answering(ByteArray(20_000_000)))
        assertEquals(UpdateFailure.Damaged, stopped { fetch(told::add) })

        server.enqueue(MockResponse.Builder().chunkedBody(Buffer().write(ByteArray(20_000_000))).build())
        assertEquals("of no announced length", UpdateFailure.Damaged, stopped { fetch(told::add) })

        assertTrue("most written: ${told.max()}", told.max() <= expected.bytes)
        assertFalse(place.exists())
    }

    @Test
    fun `any status but 200 is a failure, whatever comes with it`() {
        listOf(201, 206, 403, 404, 429, 500, 503).forEach { code ->
            server.enqueue(answering(apk).newBuilder().code(code).build())
            assertEquals("$code", UpdateFailure.Unreachable, stopped { fetch() })
            assertFalse("$code", place.exists())
        }
    }

    @Test
    fun `a connection that drops, or never opens, leaves no file`() {
        server.enqueue(answering(apk).newBuilder().onResponseBody(SocketEffect.CloseSocket()).build())
        assertEquals(UpdateFailure.Unreachable, stopped { fetch() })
        assertFalse(place.exists())

        val gone = addressOf(server)
        server.close()
        assertEquals(UpdateFailure.Unreachable, stopped { downloads(gone).fetch("0.7.0", expected) {} })
        assertFalse(place.exists())
    }

    @Test(timeout = 30_000)
    fun `a cancel stops the download and leaves no file`() {
        // At this rate it would take five minutes.
        server.enqueue(answering(apk).newBuilder().throttleBody(bytesPerPeriod = 1_000, period = 1, TimeUnit.SECONDS).build())
        val begun = CompletableDeferred<Unit>()
        runBlocking(Dispatchers.Default) {
            val download = async { downloads().fetch("0.7.0", expected) { begun.complete(Unit) } }
            begun.await()
            assertTrue("there while it downloads", place.exists())
            download.cancel()
            download.join()
        }
        assertFalse(place.exists())
    }

    @Test
    fun `a file left from before is replaced, and gone when the new one fails`() {
        place.parentFile.mkdirs()
        place.writeBytes(ByteArray(900_000))
        server.enqueue(answering(apk))
        fetch()
        assertArrayEquals(apk, place.readBytes())

        server.enqueue(answering(apk).newBuilder().code(404).build())
        assertEquals(UpdateFailure.Unreachable, stopped { fetch() })
        assertFalse(place.exists())
    }

    @Test
    fun `a file that cannot be made is a phone with no room`() {
        server.enqueue(answering(apk))
        val inFile = File(folder.newFile("taken"), "SidelineRadio.apk")

        assertEquals(UpdateFailure.NoRoom, stopped { ReleaseDownloads(OkHttpClient(), addressOf(server), inFile, Dispatchers.IO).fetch("0.7.0", expected) {} })
    }

    @Test
    fun `the file goes when it is deleted, and may be gone already`() {
        server.enqueue(answering(apk))
        fetch()

        runBlocking { downloads().delete() }
        assertFalse(place.exists())
        runBlocking { downloads().delete() }
    }

    @Test
    fun `a copy is counted and hashed as it is written`() = runBlocking {
        val out = ByteArrayOutputStream()

        val counted = ByteArrayInputStream(apk).copyCounted(out, most = expected.bytes)

        assertEquals(expected, counted)
        assertArrayEquals(apk, out.toByteArray())
        assertEquals(ApkFile(0, sha256(ByteArray(0))), ByteArrayInputStream(ByteArray(0)).copyCounted(ByteArrayOutputStream(), most = 1))
    }

    @Test
    fun `a copy tells a full phone from a source that fails`() {
        val full = object : OutputStream() {
            override fun write(byte: Int) = throw IOException("No space left on device")
        }
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("Connection reset")
        }

        assertEquals(UpdateFailure.NoRoom, stopped { ByteArrayInputStream(apk).copyCounted(full, most = expected.bytes) })
        assertThrows(IOException::class.java) { runBlocking { broken.copyCounted(ByteArrayOutputStream(), most = 1) } }
    }

    private fun fetch(onBytes: (Long) -> Unit = {}) = runBlocking { downloads().fetch("0.7.0", expected, onBytes) }

    private fun downloads(releases: HttpUrl = addressOf(server), client: OkHttpClient = OkHttpClient()) = ReleaseDownloads(client, releases, place, Dispatchers.IO)

    private fun addressOf(server: MockWebServer, scheme: String = "http"): HttpUrl = HttpUrl.Builder().scheme(scheme).host("127.0.0.1").port(server.port).addPathSegments("releases/download/").build()

    private fun answering(body: ByteArray): MockResponse = MockResponse.Builder().body(Buffer().write(body)).build()

    private fun redirectingTo(address: HttpUrl): MockResponse = MockResponse.Builder().code(302).addHeader(name = "Location", value = address.toString()).build()

    private fun stopped(work: suspend () -> Unit): UpdateFailure = assertThrows(UpdateStopped::class.java) { runBlocking { work() } }.failure

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
}
