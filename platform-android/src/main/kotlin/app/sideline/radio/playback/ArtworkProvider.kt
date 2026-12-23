package app.sideline.radio.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.sideline.radio.AppGraph
import kotlinx.coroutines.runBlocking
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Serves team logos, podcast artwork and the pictures of games ([Covers]) to a car and to the phone's media controls.
 *
 * Android Auto does not load images from the web: it only opens content URIs. Each image is
 * fetched or made on the first request and kept in the cache directory (see [Covers]).
 *
 * Exported, so the car can open it, and so can any other app: it serves only the addresses [uriFor]
 * signed ([ArtworkAddresses]) and refuses any other with [FileNotFoundException].
 */
class ArtworkProvider : ContentProvider() {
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
        val artwork = issued(uri, app.artworkAddresses)
        val standIn = uri.getBooleanQueryParameter(STAND_IN, false)
        val file = try {
            runBlocking { app.covers.file(artwork, standIn) }
        } catch (failure: IOException) {
            // FileNotFoundException, what a ContentProvider throws, takes no cause in its constructor.
            throw FileNotFoundException("$artwork: ${failure.message}").apply { initCause(failure) }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** What [uri] names; [FileNotFoundException] for one this app did not give out. */
    private fun issued(uri: Uri, addresses: ArtworkAddresses): Artwork = artworkAt(uri, addresses)
        ?: throw FileNotFoundException("Not an artwork address this app gave out: $uri")

    companion object {
        private const val AUTHORITY = "app.sideline.radio.artwork"

        // Not signed: all it changes is which of a signed cover's own images is served.
        private const val STAND_IN = "standIn"

        /**
         * Where the provider serves [artwork]. Signed by [addresses]: the provider refuses an address that is not. With
         * [standIn], a cover not made yet is served as its single image if that is on this device, for whoever then puts
         * another address in its place ([CardPicture]).
         */
        fun uriFor(artwork: Artwork, addresses: ArtworkAddresses, standIn: Boolean = false): Uri {
            val uri = Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(addresses.issue(artwork.encoded()))
            if (standIn && artwork is Artwork.Cover) uri.appendQueryParameter(STAND_IN, "true")
            return uri.build()
        }

        /** What [uriFor] made [uri] for, signed by [addresses]; null for any other URI. */
        fun artworkAt(uri: Uri, addresses: ArtworkAddresses): Artwork? = uri.pathSegments.singleOrNull()?.let(addresses::addressOf)?.let(::decodedArtwork)
    }
}
