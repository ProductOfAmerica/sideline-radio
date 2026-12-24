package app.sideline.radio.data

import app.sideline.radio.core.Clock
import app.sideline.radio.sync.Counter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class CachedFilesTest {

    private lateinit var directory: File
    private lateinit var files: CachedFiles

    /** Whatever escaped from making a file again. In the app it would crash it, so here it fails the test. */
    private val escaped = mutableListOf<Throwable>()

    /** Where files are made again; [refreshes] waits for them. */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, exception -> synchronized(escaped) { escaped += exception } })

    /** What every file in these tests holds when whole. */
    private val whole = ByteArray(64 * 1024) { it.toByte() }

    /** What a file made before holds. */
    private val old = byteArrayOf(1, 2, 3)

    private val day = 1.days.inWholeMilliseconds

    /** The device's time, which the files' modified times are in. */
    private val clock = Clock { kotlin.time.Clock.System.now() }

    /** For a file that is there, or not old: asking to make it is a failure of the test. */
    private val never: suspend () -> (OutputStream) -> Unit = { throw AssertionError("made when it should not be") }

    /** Writes [whole] a piece at a time, slowly, as a busy phone might. */
    private val slowly: (OutputStream) -> Unit = { out ->
        for (start in whole.indices step 4096) {
            out.write(whole, start, 4096)
            Thread.sleep(1)
        }
    }

    /** Writes part of [whole], then fails as a full disk does. */
    private val failingPartway: (OutputStream) -> Unit = { out ->
        out.write(whole, 0, 4096)
        throw IOException("No space left on device")
    }

    @Before
    fun setUp() {
        directory = Files.createTempDirectory("cached").toFile()
        files = CachedFiles(directory, background, refreshAfter = null, clock = clock)
    }

    @After
    fun tearDown() {
        background.cancel()
        directory.deleteRecursively()
        assertEquals(emptyList<Throwable>(), synchronized(escaped) { escaped.toList() })
    }

    @Test
    fun `callers asking for one name at once make it once, and each gets it whole`() = runBlocking {
        val made = Counter()

        val read = (1..24).map {
            async(Dispatchers.IO) {
                files.getNew("logo-120x78-fit") {
                    made.next()
                    delay(20)
                    slowly
                }.readBytes()
            }
        }.awaitAll()

        assertEquals(1L, made.count)
        read.forEach { assertArrayEquals(whole, it) }
        assertEquals(listOf("logo-120x78-fit"), left())
    }

    @Test
    fun `a file is told of once it is whole, and one being made is not waited for`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val making = async(Dispatchers.IO) {
            files.getNew("logo-120x78-fit") {
                started.complete(Unit)
                finish.await()
                slowly
            }
        }
        started.await()

        assertNull(withTimeout(5_000) { files.kept("logo-120x78-fit") })
        finish.complete(Unit)
        making.await()

        assertArrayEquals(whole, files.kept("logo-120x78-fit")?.readBytes())
    }

    @Test
    fun `a write that fails partway fails the caller and leaves nothing behind`() = runBlocking {
        assertThrows(IOException::class.java) {
            runBlocking { files.getNew("logo-120x78-fit") { failingPartway } }
        }

        assertEquals(emptyList<String>(), left())
    }

    @Test
    fun `when the one making it fails, a caller that was waiting makes it`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val fail = CompletableDeferred<Unit>()
        val first = async(Dispatchers.IO) {
            runCatching {
                files.getNew("logo-120x78-fit") {
                    started.complete(Unit)
                    fail.await()
                    throw IOException("Connection reset")
                }
            }
        }
        started.await()
        val second = async(Dispatchers.IO) { files.getNew("logo-120x78-fit") { slowly }.readBytes() }
        // Time for the second to queue behind the first. Arriving later it would pass too, but
        // without the hand-over this test is about.
        delay(100)
        fail.complete(Unit)

        assertTrue(first.await().isFailure)
        assertArrayEquals(whole, second.await())
        assertEquals(listOf("logo-120x78-fit"), left())
    }

    @Test
    fun `different names are made side by side`() = runBlocking {
        val aStarted = CompletableDeferred<Unit>()
        val bMade = CompletableDeferred<Unit>()
        val first = async(Dispatchers.IO) {
            files.getNew("logo-a") {
                aStarted.complete(Unit)
                // Never done if "b" has to wait for "a".
                withTimeout(5_000) { bMade.await() }
                slowly
            }
        }
        aStarted.await()
        files.getNew("logo-b") { slowly }
        bMade.complete(Unit)

        assertArrayEquals(whole, first.await().readBytes())
    }

    @Test
    fun `a file made within thirty days is served and left alone`() = runBlocking {
        made("logo", daysAgo = 29)

        val served = files.get("logo", make = never, remake = never)
        refreshes()

        assertArrayEquals(old, served.readBytes())
    }

    @Test
    fun `an old file is still served at once, and made again in the background after the launch`() = runBlocking {
        val launch = Job()
        val afterLaunch = CachedFiles(directory, background, refreshAfter = launch, clock = clock)
        made("logo", daysAgo = 31)

        val served = afterLaunch.get("logo", make = never, remake = {
            check(launch.isCompleted) { "made again during the launch" }
            slowly
        })

        // Served old while the launch is still under way, and not waited for.
        assertArrayEquals(old, served.readBytes())
        launch.complete()
        refreshes()
        // Replaced whole, as one file, with a new made time.
        assertArrayEquals(whole, served.readBytes())
        assertEquals(listOf("logo"), left())
        assertTrue(System.currentTimeMillis() - served.lastModified() < day)
    }

    @Test
    fun `a remake that fails keeps the old file, and is not tried again in this process`() = runBlocking {
        made("logo", daysAgo = 31)
        val tries = Counter()
        val failing: suspend () -> (OutputStream) -> Unit = {
            tries.next()
            failingPartway
        }

        files.get("logo", make = never, remake = failing)
        refreshes()
        val served = files.get("logo", make = never, remake = failing)
        refreshes()

        assertEquals(1L, tries.count)
        assertArrayEquals(old, served.readBytes())
        assertEquals(listOf("logo"), left())
    }

    @Test
    fun `the start sweep spares a file remade at thirty days and deletes one never made again by sixty`() = runBlocking {
        made("used", daysAgo = 31)
        made("unused", daysAgo = 59)
        // Left by a process that died while writing.
        made("used1234.part", daysAgo = 31)
        files.get("used", make = never, remake = { slowly })
        refreshes()

        // Thirty days on: every made time moves back by as much, as if the clock had moved.
        directory.listFiles().orEmpty().forEach { it.setLastModified(it.lastModified() - 30 * day) }
        CachedFiles(directory, background, refreshAfter = null, clock = clock).sweep()

        assertEquals(listOf("used"), left())
        assertArrayEquals(whole, File(directory, "used").readBytes())
    }

    @Test
    fun `the start sweep deletes what a process that died left half written, however new`() {
        made("logo", daysAgo = 0)
        made("logo1234.part", daysAgo = 0)

        files.sweep()

        assertEquals(listOf("logo"), left())
    }

    @Test
    fun `the start sweep deletes the files made longest ago until the rest fit the limit`() {
        listOf("oldest" to 3, "older" to 2, "newer" to 1, "newest" to 0).forEach { (name, daysAgo) -> made(name, daysAgo) }

        CachedFiles(directory, background, refreshAfter = null, clock = clock, mostBytes = 2L * old.size).sweep()

        assertEquals(listOf("newer", "newest"), left())
    }

    @Test
    fun `a file is made again after thirty days, and deleted after sixty without that`() {
        val madeAt = Instant.fromEpochMilliseconds(1_765_000_000_000L)

        assertEquals(Age.Fresh, ageOf(madeAt, now = madeAt))
        assertEquals(Age.Fresh, ageOf(madeAt, now = madeAt + 30.days))
        assertEquals(Age.Stale, ageOf(madeAt, now = madeAt + 30.days + 1.milliseconds))
        assertEquals(Age.Stale, ageOf(madeAt, now = madeAt + 60.days))
        assertEquals(Age.Abandoned, ageOf(madeAt, now = madeAt + 60.days + 1.milliseconds))
        // The clock was set back after it was made: its age is unknown, so it is made again, not deleted.
        assertEquals(Age.Stale, ageOf(madeAt, now = madeAt - 1.minutes))
    }

    private suspend fun refreshes() = background.coroutineContext.job.children.toList().joinAll()

    private fun made(name: String, daysAgo: Int) = File(directory, name).apply {
        writeBytes(old)
        setLastModified(System.currentTimeMillis() - daysAgo * day)
    }

    /** [CachedFiles.get] for a file that is not there yet. */
    private suspend fun CachedFiles.getNew(name: String, make: suspend () -> (OutputStream) -> Unit) = get(name, make, remake = never)

    private fun left(): List<String> = directory.list().orEmpty().sorted()
}
