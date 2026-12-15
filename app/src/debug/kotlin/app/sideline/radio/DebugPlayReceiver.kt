package app.sideline.radio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.sideline.radio.core.playTapped
import app.sideline.radio.rules.Playable
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

/**
 * Debug builds only. Plays any URL as a live broadcast, so a test can aim the player at
 * tools/fake_stream.py. Open the app first, then:
 *
 *     adb shell am broadcast -n app.sideline.radio/.DebugPlayReceiver --es url http://10.0.2.2:8099/live.mp3
 *
 * Add `--el endsInSeconds 120` to give the broadcast a scheduled end two minutes from now. The
 * catalog does not hold it and it names no game, so it is on air from when it plays, never in a
 * pregame or a postgame ([app.sideline.radio.core.nowPlaying]). It goes to the core as a tap's play
 * intent does, so it plays once the app's screen is attached.
 */
class DebugPlayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val url = requireNotNull(intent.getStringExtra("url")) { "Pass the stream with --es url" }
        val endsAt = intent.getLongExtra("endsInSeconds", -1).takeIf { it >= 0 }?.let { seconds -> Clock.System.now() + seconds.seconds }
        (context.applicationContext as SidelineApp).core.playTapped(
            Playable(
                id = "debug",
                streamUrl = url,
                title = "Debug stream",
                subtitle = url,
                artworkUrl = null,
                isLive = true,
                description = null,
                endsAt = endsAt,
            ),
        )
    }
}
