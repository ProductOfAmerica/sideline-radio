package app.sideline.radio.updates

import android.content.Context
import app.sideline.radio.core.ApkDownload
import app.sideline.radio.core.UpdateStopped
import app.sideline.radio.data.stayingOnHttps
import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.UpdateFailure
import app.sideline.radio.rules.apkName
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.coroutines.executeAsync
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection.HTTP_OK

/**
 * A release's APK from GitHub, over [client], into the file [place], which has to be in the app's private storage. Its address
 * is the release's own under [releases], made from the version and from nothing GitHub answered.
 */
class ReleaseDownloads(client: OkHttpClient, private val releases: HttpUrl, private val place: File, private val ioDispatcher: CoroutineDispatcher) : ApkDownload {
    private val client = client.stayingOnHttps()

    override suspend fun fetch(version: String, expected: ApkFile, onBytes: (Long) -> Unit) = withContext(ioDispatcher) {
        var whole = false
        try {
            whole = download(version, most = expected.bytes, onBytes) == expected
            if (!whole) throw UpdateStopped(UpdateFailure.Damaged)
        } finally {
            if (!whole) place.delete()
        }
    }

    override suspend fun delete() {
        withContext(ioDispatcher) { place.delete() }
    }

    private suspend fun download(version: String, most: Long, onBytes: (Long) -> Unit): ApkFile = try {
        client.newCall(requestFor(version)).executeAsync().use { response -> response.save(most, onBytes) }
    } catch (failure: IOException) {
        throw UpdateStopped(UpdateFailure.Unreachable, failure)
    }

    private fun requestFor(version: String): Request {
        val url = releases.newBuilder().addPathSegment("v$version").addPathSegment(apkName(version)).build()
        // As it is, so that what comes is counted and hashed as GitHub counted and hashed it.
        return Request.Builder().url(url).header(name = "Accept-Encoding", value = "identity").build()
    }

    /** Writes this answer into [place]. GitHub's own is a redirect to the file, which was followed: what is here is the file, or a refusal. */
    private suspend fun Response.save(most: Long, onBytes: (Long) -> Unit): ApkFile {
        if (code != HTTP_OK) throw IOException("The APK's address answered $code")
        return opened().use { out -> body.byteStream().use { source -> source.copyCounted(out, most, onBytes) } }
    }

    private fun opened(): OutputStream = orNoRoom {
        place.parentFile?.mkdirs()
        place.outputStream()
    }
}

/** The file an update's APK is downloaded to and checked in: in the app's own cache, as before Android 11 other apps can swap a file in shared storage. */
fun updateApk(context: Context): File = File(context.cacheDir, "update/SidelineRadio.apk")
