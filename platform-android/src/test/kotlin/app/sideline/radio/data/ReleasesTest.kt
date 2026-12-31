package app.sideline.radio.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.sideline.radio.core.Clock
import app.sideline.radio.data.scores.fixture
import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.NewerRelease
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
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
        assertEquals("0.7.0", releases.newerPublished.first()?.version)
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

        assertEquals("0.7.0", releases.newerPublished.first()?.version)
    }

    @Test
    fun `a request that got no answer is made again the next time`() = runTest {
        val releases = releases(backgroundScope)
        server.close()

        releases.askIfDue()

        assertNull(releases.newerPublished.first())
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

    @Test
    fun `the APK is kept from the same answer as the tag, under the store's old keys and three new ones`() = runTest {
        val store = store(backgroundScope)
        val releases = releases(store, installed = "0.6.2")
        answer(fixture("github-release-0.6.3.json"))

        releases.askIfDue()

        assertEquals(NewerRelease("0.6.3", ApkFile(4_733_514, "c0d74f09356a2295a9efcbb811779d4d7d5fe91725e32ebded4c374ed94688cc")), releases.newerPublished.first())
        releases.claimNews()
        val names = store.data.first().asMap().keys.map(Preferences.Key<*>::name)
        assertEquals(setOf("asked_at", "newest_tag", "told", "apk_tag", "apk_bytes", "apk_sha256", "version"), names.toSet())
    }

    @Test
    fun `an APK is never given with another release's tag`() = runTest {
        val store = store(backgroundScope)
        val releases = releases(store)
        answer(release("0.7.0", bytes = 1_000, digit = 'a'))
        releases.askIfDue()
        assertEquals(NewerRelease("0.7.0", ApkFile(1_000, "a".repeat(64))), releases.newerPublished.first())

        // As the build before this one, which knows of no APK, writes what it hears.
        store.edit { preferences -> preferences[stringPreferencesKey("newest_tag")] = "v0.8.0" }
        assertEquals(NewerRelease("0.8.0", apk = null), releases.newerPublished.first())

        answer(release("0.8.0", bytes = 2_000, digit = 'b'))
        assertEquals(NewerRelease("0.8.0", ApkFile(2_000, "b".repeat(64))), releases.askAgain())

        answer("""{"tag_name":"v0.9.0","assets":[]}""")
        assertEquals("a release with no APK", NewerRelease("0.9.0", apk = null), releases.askAgain())
    }

    @Test
    fun `an APK taken off its release is forgotten`() = runTest {
        val releases = releases(backgroundScope)
        answer(release("0.7.0", bytes = 1_000, digit = 'a'))
        releases.askIfDue()
        answer("""{"tag_name":"v0.7.0","assets":[]}""")

        assertEquals(NewerRelease("0.7.0", apk = null), releases.askAgain())
        assertEquals(NewerRelease("0.7.0", apk = null), releases.newerPublished.first())
    }

    @Test
    fun `an APK kept with a size or digest that cannot be right is none`() = runTest {
        val store = store(backgroundScope)
        val releases = releases(store)
        answer(release("0.7.0", bytes = 1_000, digit = 'a'))
        releases.askIfDue()

        store.edit { preferences -> preferences[longPreferencesKey("apk_bytes")] = Long.MAX_VALUE }
        assertEquals(NewerRelease("0.7.0", apk = null), releases.newerPublished.first())

        store.edit { preferences ->
            preferences[longPreferencesKey("apk_bytes")] = 1_000
            preferences[stringPreferencesKey("apk_sha256")] = "../a"
        }
        assertEquals(NewerRelease("0.7.0", apk = null), releases.newerPublished.first())
    }

    @Test
    fun `asked again, GitHub answers whenever it last did, and that counts as the day's`() = runTest {
        val releases = releases(backgroundScope)
        answer(release("0.7.0", bytes = 1_000, digit = 'a'))
        releases.askIfDue()
        now.update { it + 23.hours }
        answer(release("0.7.0", bytes = 1_000, digit = 'c'))

        assertEquals(NewerRelease("0.7.0", ApkFile(1_000, "c".repeat(64))), releases.askAgain())
        now.update { it + 2.hours }
        releases.askIfDue()

        assertEquals(2, server.requestCount)
    }

    @Test
    fun `asked again, a refusal leaves what was heard, and no answer is a failure`() = runTest {
        val releases = releases(backgroundScope)
        answer(release("0.7.0", bytes = 1_000, digit = 'a'))
        releases.askIfDue()
        server.enqueue(MockResponse.Builder().code(403).body("""{"message":"rate limit"}""").build())

        assertEquals(NewerRelease("0.7.0", ApkFile(1_000, "a".repeat(64))), releases.askAgain())
        server.close()
        val failure = runCatching { releases.askAgain() }.exceptionOrNull()
        assertTrue("$failure", failure is IOException)
    }

    @Test
    fun `an answer of any status but 200 names no release, whatever it holds`() = runTest {
        val releases = releases(backgroundScope)
        listOf(201, 206, 404, 500).forEach { code ->
            server.enqueue(MockResponse.Builder().code(code).body(release("0.7.0", bytes = 1_000, digit = 'a')).build())
            assertNull("$code", releases.askAgain())
        }
    }

    @Test
    fun `a redirect from HTTPS to HTTP is not followed`() = runTest {
        withHttpsServer { secure, address, client ->
            val releases = releases(store(backgroundScope), client = client, newest = address)
            secure.enqueue(MockResponse.Builder().code(302).addHeader(name = "Location", value = server.url("/latest").toString()).build())
            answer(release("0.7.0", bytes = 1_000, digit = 'a'))

            assertNull(releases.askAgain())
            assertEquals("nothing is asked for in the clear", 0, server.requestCount)

            secure.enqueue(MockResponse.Builder().body(release("0.7.0", bytes = 1_000, digit = 'a')).build())
            assertEquals("the certificate is trusted", "0.7.0", releases.askAgain()?.version)
        }
    }

    @Test
    fun `an answer far longer than GitHub's is not taken in`() = runTest {
        val releases = releases(backgroundScope)
        answer(release("0.7.0", bytes = 1_000, digit = 'a') + " ".repeat(2_000_000))

        releases.askIfDue()

        assertNull(releases.newerPublished.first())
    }

    private fun answer(body: String) = server.enqueue(MockResponse.Builder().body(body).build())

    private fun release(version: String, bytes: Long, digit: Char): String = """{"tag_name":"v$version","assets":[{"name":"SidelineRadio-$version.apk","state":"uploaded","size":$bytes,"digest":"sha256:${"$digit".repeat(64)}"}]}"""

    private fun store(scope: CoroutineScope): DataStore<Preferences> = testPreferencesStore(File(folder.root, "releases.preferences_pb"), scope = scope)

    private fun releases(scope: CoroutineScope) = releases(store(scope))

    private fun releases(store: DataStore<Preferences>, installed: String = "0.6.0", client: OkHttpClient = OkHttpClient(), newest: HttpUrl = server.url("/latest")) = Releases(
        store,
        client,
        newest,
        installed = { installed },
        clock = Clock { now.value },
        ioDispatcher = Dispatchers.IO,
    )
}
