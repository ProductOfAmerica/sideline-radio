package app.sideline.radio.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.sideline.radio.AppGraph
import app.sideline.radio.core.remakesOldFiles
import app.sideline.radio.data.CachedFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Serves team logos and podcast artwork to a car.
 *
 * Android Auto does not load images from the web: it only opens content URIs. Each image is
 * fetched on the first request and kept in the cache directory, and fetched again in the
 * background once it is old (see [CachedFiles]) while one of the app's screens is attached.
 *
 * Exported, so the car can open it, and so can any other app: it serves only the addresses [uriFor]
 * signed ([ArtworkAddresses]) and refuses any other with [FileNotFoundException].
 */
class ArtworkProvider : ContentProvider() {
    // One per process, as this provider is. Nothing to wait for before making old ones again.
    private val files by lazy { CachedFiles(File(checkNotNull(context).cacheDir, "artwork"), CoroutineScope(SupervisorJob()), refreshAfter = null) }

    override fun onCreate(): Boolean = true

    // Read-only, and nothing to list.
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0

    override fun getType(uri: Uri): String = "image/*"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = context ?: throw FileNotFoundException("No context")
        val app = context.applicationContext as AppGraph
        val url = issuedAddress(uri, app)
        val name = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        val file = try {
            // The notification and the car can ask for the same image at once.
            val download = downloadOf(app, url)
            // An image not on the device is fetched for the car that asked for it; an old one is
            // fetched again only while a screen is attached, never for the car alone.
            runBlocking { files.get(name, make = download, remake = download.takeIf { app.core.state.value.hosts.remakesOldFiles }) }
        } catch (e: IOException) {
            // FileNotFoundException, what a ContentProvider throws, takes no cause in its constructor.
            throw FileNotFoundException("$url: ${e.message}").apply { initCause(e) }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** The address [uri] names; [FileNotFoundException] for one this app did not give out. */
    private fun issuedAddress(uri: Uri, app: AppGraph): String = addressOf(uri, app.artworkAddresses)
        ?: throw FileNotFoundException("Not an artwork address this app gave out: $uri")

    /** Downloaded straight into the file. */
    private fun downloadOf(app: AppGraph, url: String): suspend () -> (OutputStream) -> Unit = {
        { out ->
            app.mediaClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) throw FileNotFoundException("$url answered ${response.code}")
                response.body.byteStream().copyTo(out)
            }
        }
    }

    companion object {
        private const val AUTHORITY = "app.sideline.radio.artwork"

        /** Where the provider serves [url]. Signed by [artwork]: the provider refuses an address that is not. */
        fun uriFor(url: String, artwork: ArtworkAddresses): Uri = Uri.Builder().scheme("content").authority(AUTHORITY)
            .appendPath(artwork.issue(url))
            .build()

        /** The address [uriFor] made [uri] for, signed by [artwork]; null for any other URI. */
        fun addressOf(uri: Uri, artwork: ArtworkAddresses): String? = uri.pathSegments.singleOrNull()?.let(artwork::addressOf)
    }
}
