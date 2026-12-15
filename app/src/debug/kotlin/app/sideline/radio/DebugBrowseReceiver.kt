package app.sideline.radio

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import app.sideline.radio.playback.PlaybackService

private const val TAG = "SidelineBrowse"

/**
 * Debug builds only. Browses the library the way a car does and logs what comes back, or plays
 * an item by its id alone:
 *
 *     adb shell am broadcast -n app.sideline.radio/.DebugBrowseReceiver --es parent root
 *     adb shell am broadcast -n app.sideline.radio/.DebugBrowseReceiver --es play <id>
 *     adb logcat -s SidelineBrowse
 */
class DebugBrowseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val main = ContextCompat.getMainExecutor(app)
        val connecting = MediaBrowser.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        connecting.addListener({
            val browser = connecting.get()
            val play = intent.getStringExtra("play")
            if (play != null) {
                browser.setMediaItem(MediaItem.Builder().setMediaId(play).build())
                browser.prepare()
                browser.play()
                Log.i(TAG, "asked to play $play")
                // Left connected: releasing at once would drop the command.
                return@addListener
            }
            val parent = intent.getStringExtra("parent") ?: "root"
            val children = browser.getChildren(parent, 0, Int.MAX_VALUE, null)
            children.addListener({
                val result = children.get()
                val items = result.value
                Log.i(TAG, "$parent: code=${result.resultCode} count=${items?.size}")
                items?.forEach { item ->
                    val data = item.mediaMetadata
                    val kind = if (data.isBrowsable == true) "folder" else "play"
                    Log.i(TAG, "  $kind | ${item.mediaId} | ${data.title} | ${data.artist} | ${data.artworkUri}")
                }
                browser.release()
            }, main)
        }, main)
    }
}
