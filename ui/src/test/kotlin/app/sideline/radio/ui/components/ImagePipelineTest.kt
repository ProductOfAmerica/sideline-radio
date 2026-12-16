package app.sideline.radio.ui.components

import android.content.Context
import android.content.ContextWrapper
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Host
import app.sideline.radio.core.Hosts
import app.sideline.radio.core.remakesOldFiles
import app.sideline.radio.data.CachedFiles
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.network.CacheStrategy
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.request.CachePolicy
import coil3.request.Options
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.size.Size
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit

private const val LOGO = "https://example.com/logo.png"
private val THUMBNAIL = Thumbnail(LOGO, 84, 84, crop = false)

/** The rules of the image pipeline that the JVM can reach: one request for a list image, and what is kept. */
class ImagePipelineTest {

    // Enough of a context for a request and a fetcher, which only keep it here.
    private val context: Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }

    private val directory: File = Files.createTempDirectory("thumbnails").toFile()

    // Remakes wait for a first frame that never comes, so none runs in a test.
    private val background = CoroutineScope(Job())

    /** The device's time, which the files' modified times are in. */
    private val clock = Clock { kotlin.time.Clock.System.now() }
    private val files = CachedFiles(directory, background, refreshAfter = Job(), clock = clock)

    @After
    fun tearDown() {
        background.cancel()
        directory.deleteRecursively()
    }

    @Test
    fun `a list image's request states its size, scale and precision, so a preload and the row's request are one cache entry`() {
        val preload = listImage(context, LOGO, widthPx = 84, heightPx = 84, crop = false)
        val row = listImage(context, LOGO, widthPx = 84, heightPx = 84, crop = false)

        assertEquals(Thumbnail(LOGO, 84, 84, crop = false), preload.data)
        assertEquals(preload.data, row.data)
        assertEquals(Size(84, 84), runBlocking { preload.sizeResolver.size() })
        assertEquals(Scale.FIT, preload.scale)
        assertEquals(Precision.INEXACT, preload.precision)
        // Cropped art meets its box filled, both when its file is made and when it is loaded.
        assertEquals(Scale.FILL, listImage(context, LOGO, widthPx = 112, heightPx = 63, crop = true).scale)
    }

    @Test
    fun `list images are software bitmaps`() {
        assertFalse(listImage(context, LOGO, widthPx = 84, heightPx = 84, crop = false).allowHardware)
    }

    @Test
    fun `an old thumbnail read with no screen attached is refused to the memory cache, so a later load can make it again`() {
        val old = thumbnailFile(daysOld = 31)
        val fetcher = fetcher(Hosts(), memory = CachePolicy.ENABLED)

        val refused = assertThrows(IOException::class.java) { runBlocking { fetcher.fetch() } }
        assertEquals("$LOGO: an old thumbnail is not kept in memory before it may be made again", refused.message)
        assertEquals("the file is left as it was", 31, ageInDays(old))
    }

    @Test
    fun `with a screen attached an old thumbnail is served, and a fresh one always is`() {
        val old = thumbnailFile(daysOld = 31)
        assertEquals(old, served(fetcher(Hosts().attach(Host.Screen), memory = CachePolicy.ENABLED)))

        val fresh = thumbnailFile(daysOld = 1)
        assertEquals(fresh, served(fetcher(Hosts(), memory = CachePolicy.ENABLED)))
    }

    @Test
    fun `a load that keeps nothing in memory, as the widget's, is served an old thumbnail with no screen attached`() {
        val old = thumbnailFile(daysOld = 31)

        assertEquals(old, served(fetcher(Hosts(), memory = CachePolicy.READ_ONLY)))
    }

    @OptIn(ExperimentalCoilApi::class)
    @Test
    fun `only a successful answer is kept on disk`() {
        val options = Options(context)
        val request = NetworkRequest(LOGO)
        fun written(code: Int) = runBlocking { SuccessesOnly.write(null, request, NetworkResponse(code = code), options) }

        assertEquals(CacheStrategy.WriteResult.DISABLED, written(404))
        assertEquals(CacheStrategy.WriteResult.DISABLED, written(500))
        assertEquals(CacheStrategy.WriteResult.DISABLED, written(304))
        val ok = NetworkResponse(code = 200)
        assertEquals(runBlocking { CacheStrategy.DEFAULT.write(null, request, ok, options) }, runBlocking { SuccessesOnly.write(null, request, ok, options) })
    }

    /** The fetcher for [THUMBNAIL] as SidelineApp builds it, remakes allowed as [hosts] say, for a load with [memory]. */
    private fun fetcher(hosts: Hosts, memory: CachePolicy) = ThumbnailFetcher.Factory(files, clock, refreshes = { hosts.remakesOldFiles })
        .create(THUMBNAIL, Options(context, memoryCachePolicy = memory), ImageLoader.Builder(context).build())

    /** The file [fetcher] serves its image from. */
    private fun served(fetcher: Fetcher): File = runBlocking { (fetcher.fetch() as SourceFetchResult).source.file().toFile() }

    /** The file [THUMBNAIL] is kept in, made [daysOld] days ago. */
    private fun thumbnailFile(daysOld: Long): File {
        directory.listFiles()?.forEach(File::delete)
        // The name ThumbnailFetcher gives it: the address's SHA-256, then the size and the fit.
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(LOGO.toByteArray()).joinToString("") { "%02x".format(it) }
        val file = File(directory, "$digest-84x84-fit")
        file.writeBytes(byteArrayOf(1))
        file.setLastModified(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(daysOld))
        return file
    }

    private fun ageInDays(file: File): Long = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - file.lastModified())
}
