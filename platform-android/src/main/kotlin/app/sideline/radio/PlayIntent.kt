package app.sideline.radio

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore

/**
 * `:app`'s activity, named as the manifest names it: this module cannot name the class. Opened with
 * `Intent(context, MainActivity::class.java)` before, which makes the same component.
 */
const val MAIN_ACTIVITY = "app.sideline.radio.MainActivity"

/** The extra [playIntent] puts the broadcast on, which MainActivity reads. */
const val EXTRA_CONTENT_UID = "app.sideline.radio.CONTENT_UID"

/** Set on [openPlayerIntent], which MainActivity reads. */
const val EXTRA_OPEN_PLAYER = "app.sideline.radio.OPEN_PLAYER"

/**
 * Opens the app on the player, for the media session's notification and lock screen card and the pinned score. Its data
 * keeps their PendingIntent apart from the game-time service's: extras do not tell two apart.
 */
fun openPlayerIntent(context: Context): Intent = appIntent(context)
    .setData(Uri.fromParts("sideline-player", "open", null))
    .putExtra(EXTRA_OPEN_PLAYER, true)

/** Opens the app and starts the broadcast [contentUid], for a home screen widget row or a reminder. */
fun playIntent(context: Context, contentUid: String): Intent = appIntent(context).putExtra(EXTRA_CONTENT_UID, contentUid)

/**
 * Whether an assistant opened the app with this, to play what the listener said ("Play Iowa on Sideline Radio"). It always
 * gives the words, if only as an empty string (https://developer.android.com/guide/components/intents-common#PlaySearch).
 * Without them this is Android 17 opening the app again after an update, with the action its task began with and no extras
 * (PackageUpdateController in AOSP's android-17.0.0_r2), and nobody asked for audio.
 */
fun Intent.isVoiceRequest(): Boolean = action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH && hasExtra(SearchManager.QUERY)

private fun appIntent(context: Context): Intent = Intent().setClassName(context, MAIN_ACTIVITY)
    // Started from outside an activity, as PendingIntent.getActivity requires.
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
