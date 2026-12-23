@file:OptIn(UnstableApi::class)

package app.sideline.radio.playback

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaButtonReceiver
import app.sideline.radio.AppGraph
import app.sideline.radio.core.ResumeCard
import app.sideline.radio.core.card
import app.sideline.radio.platform.R
import kotlinx.coroutines.runBlocking
import java.io.IOException

/** The connection hint [PlayerConnection]'s controller gives, by which the session tells the app's screens from a button outside. */
internal const val FROM_APP_SCREEN = "app.sideline.radio.FROM_APP_SCREEN"

private val PLAY_KEYS = setOf(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK)

/** Starts [PlaybackService] for a play button pressed while it is not running, only when there is something to resume. */
class ResumeReceiver : MediaButtonReceiver() {
    // Android asks for the answer at once, so the history, a small file, is read here and now.
    override fun shouldStartForegroundService(context: Context, intent: Intent): Boolean {
        val app = context.applicationContext as AppGraph
        return try {
            runBlocking { app.listeningHistory.resumable() }.card(app.clock.now()) != null
        } catch (_: IOException) {
            false
        }
    }
}

/** Whether [this] is a play button's press, sent to start or command the service. */
internal fun Intent.isPlayButton(): Boolean {
    if (action != Intent.ACTION_MEDIA_BUTTON) return false
    val key = IntentCompat.getParcelableExtra(this, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
    return key != null && key.action == KeyEvent.ACTION_DOWN && key.keyCode in PLAY_KEYS
}

/**
 * Puts this service in the foreground under Media3's own notification id and channel, so that the player's notification
 * takes this one's place. False when Android refuses, as it may for an intent no button sent.
 */
internal fun Service.holdForeground(): Boolean {
    val channel = DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID
    NotificationManagerCompat.from(this).createNotificationChannel(
        NotificationChannelCompat.Builder(channel, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(DefaultMediaNotificationProvider.DEFAULT_CHANNEL_NAME_RESOURCE_ID))
            .build(),
    )
    val notification = NotificationCompat.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_stat_sideline)
        .setContentTitle("Resuming")
        .setOnlyAlertOnce(true)
        .build()
    return try {
        ServiceCompat.startForeground(this, DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        true
    } catch (_: IllegalStateException) {
        false
    }
}

/** This card as a media item: System UI's, which it would resume, or a car's row, its picture laid out as [layout]. */
internal fun ResumeCard.toMediaItem(artwork: ArtworkAddresses, layout: CoverLayout = CoverLayout.Card): MediaItem = MediaItem.Builder()
    .setMediaId(id)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(subtitle)
            .setArtworkUri(artworkOf(artworkUrl, crests, layout)?.let { ArtworkProvider.uriFor(it, artwork) })
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .build(),
    )
    .build()
