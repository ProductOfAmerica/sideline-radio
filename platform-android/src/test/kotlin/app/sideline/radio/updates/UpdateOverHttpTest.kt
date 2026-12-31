package app.sideline.radio.updates

import app.sideline.radio.core.ApkInstaller
import app.sideline.radio.core.Clock
import app.sideline.radio.core.UpdatePorts
import app.sideline.radio.core.Updating
import app.sideline.radio.core.stateAt
import app.sideline.radio.data.Releases
import app.sideline.radio.data.testPreferencesStore
import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.PackageFacts
import app.sideline.radio.rules.UpdateFailure
import app.sideline.radio.rules.UpdateState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.security.MessageDigest
import kotlin.random.Random
import kotlin.time.Instant

private const val SESSION = 41
private val INSTALLED = PackageFacts("app.sideline.radio", versionCode = 6_003, signers = setOf("releasekey"))

/** An update from GitHub's answer to Android's installer, with every part but those two the app's own. */
class UpdateOverHttpTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val github = GitHub()
    private val android = Installer()
    private val place by lazy { File(folder.root, "update/SidelineRadio.apk") }

    @Before
    fun start() = github.start()

    @After
    fun stop() = github.close()

    @Test
    fun `the release GitHub names is downloaded once, and Android gets its very bytes`() = runTest {
        val releases = releases()
        val updating = updating(releases)
        releases.askIfDue()
        val newer = checkNotNull(updating.newer.first())
        assertEquals("0.7.0", newer.version)

        updating.start(newer)
        assertEquals(SESSION, android.committed.await())

        assertArrayEquals(github.apk, android.session.toByteArray())
        assertEquals("GitHub's API is asked once, before the tap", listOf("/latest", "/releases/download/v0.7.0/SidelineRadio-0.7.0.apk"), github.asked)
    }

    @Test
    fun `a file swapped since GitHub was asked is refused, and taken once GitHub is asked about it again`() = runTest {
        val releases = releases()
        val updating = updating(releases)
        releases.askIfDue()
        github.apk = Random(seed = 8).nextBytes(200_000)

        updating.start(checkNotNull(updating.newer.first()))
        val failed = updating.state.first { state -> state is UpdateState.Failed } as UpdateState.Failed
        assertEquals(UpdateFailure.Damaged, failed.failure)
        assertFalse("nothing of it is left", place.exists())
        assertFalse(android.committed.isCompleted)

        updating.start(checkNotNull(updating.newer.first()))
        android.committed.await()
        assertArrayEquals(github.apk, android.session.toByteArray())
    }

    private fun TestScope.releases() = Releases(
        testPreferencesStore(File(folder.root, "releases.preferences_pb"), scope = backgroundScope),
        OkHttpClient(),
        github.address("/latest"),
        installed = { "0.6.3" },
        clock = Clock { Instant.parse("2026-12-31T18:00:00Z") },
        ioDispatcher = Dispatchers.IO,
    )

    private fun TestScope.updating(releases: Releases): Updating {
        val download = ReleaseDownloads(OkHttpClient(), github.address("/releases/download/"), place, Dispatchers.IO)
        return Updating(UpdatePorts(releases, download, android), releaseSigner = "releasekey", MutableStateFlow(stateAt(Instant.parse("2026-12-31T18:00:00Z"))), backgroundScope)
    }

    /** A server that has one release and says of it what is so. */
    private class GitHub {
        var apk = Random(seed = 7).nextBytes(300_000)
        val asked = mutableListOf<String>()
        private val server = MockWebServer()

        fun start() {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    asked += request.url.encodedPath
                    val body = if (request.url.encodedPath == "/latest") Buffer().writeUtf8(answer()) else Buffer().write(apk)
                    return MockResponse.Builder().body(body).build()
                }
            }
            server.start(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port = 0)
        }

        fun close() = server.close()

        fun address(path: String) = server.url(path)

        private fun answer(): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(apk).toHexString()
            return """{"tag_name":"v0.7.0","assets":[{"name":"SidelineRadio-0.7.0.apk","state":"uploaded","size":${apk.size},"digest":"sha256:$digest"}]}"""
        }
    }

    /** Android's installer, whose one session takes the downloaded file as InstallerOnDevice writes it there. */
    private inner class Installer : ApkInstaller {
        val session = ByteArrayOutputStream()
        val committed = CompletableDeferred<Int>()
        override val ownPackage: String = INSTALLED.packageName

        override fun installsForbidden(): Boolean = false

        override suspend fun installed(): PackageFacts = INSTALLED

        override suspend fun downloaded(): PackageFacts = INSTALLED.copy(versionCode = 7_000)

        override fun sessions(): List<Int> = emptyList()

        override suspend fun open(): Int = SESSION.also { session.reset() }

        override suspend fun write(session: Int): ApkFile = place.inputStream().use { source -> source.copyCounted(this.session, most = place.length()) }

        override fun commit(session: Int) {
            committed.complete(session)
        }

        override fun abandon(session: Int) = Unit

        override fun isSystemApp(packageName: String): Boolean = false
    }
}
