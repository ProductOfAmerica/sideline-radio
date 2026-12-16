package app.sideline.radio.ui.components

import android.graphics.Bitmap
import android.os.Build
import app.sideline.radio.core.Clock
import app.sideline.radio.data.Age
import app.sideline.radio.data.CachedFiles
import app.sideline.radio.data.ageOf
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.annotation.ExperimentalCoilApi
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.network.CacheStrategy
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import kotlin.time.Instant

/** HTTP's successful statuses, 2xx. */
private val HTTP_SUCCESS = 200..299

/**
 * An image as a list shows it: [url] shrunk to [widthPx] by [heightPx].
 *
 * The servers only hand out originals, and podcast artwork runs to several hundred KB a piece.
 * Decoding that for every row is what makes a list fill in late. So the first time an image is
 * shown at a size, the shrunken result is written to disk, a few KB, and every later load
 * reads that file and never the original. An old file is made again in the background (see
 * [CachedFiles]).
 */
data class Thumbnail(val url: String, val widthPx: Int, val heightPx: Int, val crop: Boolean) {
    /** How the image meets its box, both when the file is made and whenever it is loaded. */
    val scale: Scale get() = if (crop) Scale.FILL else Scale.FIT
}

class ThumbnailKeyer : Keyer<Thumbnail> {
    override fun key(data: Thumbnail, options: Options): String = "${data.url}|${data.widthPx}x${data.heightPx}|${if (data.crop) "crop" else "fit"}"
}

class ThumbnailFetcher(
    private val data: Thumbnail,
    private val options: Options,
    private val loader: ImageLoader,
    private val files: CachedFiles,
    /** What a file's age is measured against, as [files] measures it. */
    private val clock: Clock,
    /** Whether an old thumbnail may be fetched again now. When not, it is also kept out of memory: see [fetch]. */
    private val refreshes: () -> Boolean,
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val thumbnail = data
        val imageLoader = loader
        // A remake waits in the background, maybe past this screen, so it holds the app only.
        val app = options.context.applicationContext
        // From the server, as Coil hands back its disk copy however old it is. That copy is
        // left alone, so a remake that fails costs the screens showing the original nothing.
        val remake: suspend () -> (OutputStream) -> Unit = { make(thumbnail, imageLoader, app, network = CachePolicy.ENABLED, disk = CachePolicy.DISABLED) }
        val refreshing = refreshes()
        val file = files.get(
            thumbnail.fileName(),
            // From Coil's disk copy of the original when it has one, so another size, or a start
            // with no network, costs no download.
            make = { make(thumbnail, imageLoader, options.context, network = options.networkCachePolicy, disk = CachePolicy.ENABLED) },
            remake = remake.takeIf { refreshing },
        )
        // An old file is made again only when a load reaches this fetcher with remakes allowed. One
        // read before that and kept in memory would keep every later load in the process from
        // reaching it, so such a load is refused instead (one while no screen is attached; the
        // widget keeps nothing in memory). A screen's own load then reads it and has it made again.
        if (!refreshing && options.memoryCachePolicy.writeEnabled) {
            when (ageOf(madeAt = Instant.fromEpochMilliseconds(file.lastModified()), now = clock.now())) {
                Age.Fresh -> Unit
                Age.Stale, Age.Abandoned -> throw IOException("${data.url}: an old thumbnail is not kept in memory before it may be made again")
            }
        }
        return SourceFetchResult(ImageSource(file.toOkioPath(), FileSystem.SYSTEM), mimeType = null, dataSource = DataSource.DISK)
    }

    private companion object {
        // Both keep transparency, which logos need. The lossy kind is far smaller but newer.
        val FORMAT: Bitmap.CompressFormat =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.PNG
        const val QUALITY = 90

        suspend fun make(
            data: Thumbnail,
            loader: ImageLoader,
            context: PlatformContext,
            network: CachePolicy,
            disk: CachePolicy,
        ): (OutputStream) -> Unit {
            val original = ImageRequest.Builder(context)
                .data(data.url)
                .size(width = data.widthPx, height = data.heightPx)
                .scale(data.scale)
                // Never enlarged: the row scales what it draws.
                .precision(Precision.INEXACT)
                // Pixels must be readable, and the thumbnail is what belongs in the memory cache.
                .allowHardware(false)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .diskCachePolicy(disk)
                .networkCachePolicy(network)
                .build()
            val bitmap = when (val result = loader.execute(original)) {
                is SuccessResult -> result.image.toBitmap()
                is ErrorResult -> throw IOException("${data.url} did not load", result.throwable)
            }
            return { out ->
                // False when the stream failed, as it does when the storage is full.
                if (!bitmap.compress(FORMAT, QUALITY, out)) throw IOException("The thumbnail of ${data.url} could not be written")
            }
        }
    }

    class Factory(private val files: CachedFiles, private val clock: Clock, private val refreshes: () -> Boolean) : Fetcher.Factory<Thumbnail> {
        // Coil asks this factory for a fetcher per request, with the request's own data and options, so it cannot be built in the root.
        @Suppress("ConstructionOutsideRoot")
        override fun create(data: Thumbnail, options: Options, imageLoader: ImageLoader): Fetcher = ThumbnailFetcher(data, options, imageLoader, files, clock, refreshes)
    }
}

/**
 * What Coil keeps on disk from the network: successful answers only. Coil also keeps a 404 and
 * the like, then hands it back for good without asking the server again, and a thumbnail is
 * made from that disk copy, so one bad moment would leave a list image blank for good.
 */
@OptIn(ExperimentalCoilApi::class)
object SuccessesOnly : CacheStrategy {
    override suspend fun read(cacheResponse: NetworkResponse, networkRequest: NetworkRequest, options: Options): CacheStrategy.ReadResult = CacheStrategy.DEFAULT.read(cacheResponse, networkRequest, options)

    override suspend fun write(
        cacheResponse: NetworkResponse?,
        networkRequest: NetworkRequest,
        networkResponse: NetworkResponse,
        options: Options,
    ): CacheStrategy.WriteResult = if (networkResponse.code in HTTP_SUCCESS) CacheStrategy.DEFAULT.write(cacheResponse, networkRequest, networkResponse, options) else CacheStrategy.WriteResult.DISABLED
}

private fun Thumbnail.fileName(): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
    return "${digest.toHexString()}-${widthPx}x$heightPx-${if (crop) "crop" else "fit"}"
}
