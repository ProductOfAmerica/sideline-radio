package app.sideline.radio

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaConstants
import androidx.media3.session.SessionToken
import app.sideline.radio.playback.PlaybackService
import com.google.common.collect.ImmutableList
import java.util.concurrent.Executor

private const val TAG = "SidelineBrowse"

/**
 * Debug builds only. Browses the library the way a car does and logs what comes back, searches it, or plays
 * an item by its id alone or by words, as a voice request does:
 *
 *     adb shell am broadcast -n app.sideline.radio/.DebugBrowseReceiver --es parent root
 *     adb shell am broadcast -n app.sideline.radio/.DebugBrowseReceiver --es search iowa
 *     adb shell am broadcast -n app.sideline.radio/.DebugBrowseReceiver --es play <id>
 *     adb shell am broadcast -n app.sideline.radio/.DebugBrowseReceiver --es voice "'iowa state'"
 *     adb logcat -s SidelineBrowse
 */
@OptIn(UnstableApi::class)
class DebugBrowseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val main = ContextCompat.getMainExecutor(app)
        val connecting = MediaBrowser.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        connecting.addListener({
            val browser = connecting.get()
            val play = intent.getStringExtra("play")
            val voice = intent.getStringExtra("voice")
            val search = intent.getStringExtra("search")
            when {
                play != null -> playItem(browser, MediaItem.Builder().setMediaId(play).build())
                voice != null -> playItem(browser, MediaItem.Builder().setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery(voice).build()).build())
                search != null -> logSearch(browser, search, main)
                else -> logChildren(browser, intent.getStringExtra("parent") ?: "root", main)
            }
        }, main)
    }

    private fun playItem(browser: MediaBrowser, item: MediaItem) {
        browser.setMediaItem(item)
        browser.prepare()
        browser.play()
        // Left connected: releasing at once would drop the command.
        Log.i(TAG, "asked to play ${item.mediaId} ${item.requestMetadata.searchQuery.orEmpty()}")
    }

    private fun logSearch(browser: MediaBrowser, query: String, main: Executor) {
        browser.search(query, null).addListener({
            val results = browser.getSearchResult(query, 0, Int.MAX_VALUE, null)
            results.addListener({ log(browser, "search $query", results.get()) }, main)
        }, main)
    }

    private fun logChildren(browser: MediaBrowser, parent: String, main: Executor) {
        val children = browser.getChildren(parent, 0, Int.MAX_VALUE, null)
        children.addListener({ log(browser, parent, children.get()) }, main)
    }

    private fun log(browser: MediaBrowser, asked: String, result: LibraryResult<ImmutableList<MediaItem>>) {
        val items = result.value
        Log.i(TAG, "$asked: code=${result.resultCode} count=${items?.size}")
        items?.forEach { item ->
            val data = item.mediaMetadata
            val kind = if (data.isBrowsable == true) "folder" else "play"
            val group = data.extras?.getString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE)
            Log.i(TAG, "  $kind | $group | ${item.mediaId} | ${data.title} | ${data.artist} | ${data.artworkUri}")
        }
        browser.release()
    }
}
