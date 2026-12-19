package app.sideline.radio.widget

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import app.sideline.radio.playback.PlaybackService

/**
 * What a tap on the pause button of the widget's playing row starts [PlaybackService] with: a pause key, which Media3
 * carries out as it does the notification's buttons, from the notification's controller. Not PlayerConnection, whose
 * commands are dropped while no activity is started, as when the home screen shows.
 * See https://github.com/androidx/media/blob/1.11.1/libraries/session/src/main/java/androidx/media3/session/MediaSessionService.java
 * (onStartCommand) for how the service reads it.
 */
fun pauseIntent(context: Context): Intent = Intent(Intent.ACTION_MEDIA_BUTTON)
    .setComponent(ComponentName(context, PlaybackService::class.java))
    .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
