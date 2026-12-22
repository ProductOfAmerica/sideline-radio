package app.sideline.radio

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * `:app`'s activity, named as the manifest names it: this module cannot name the class. Opened with
 * `Intent(context, MainActivity::class.java)` before, which makes the same component.
 */
const val MAIN_ACTIVITY = "app.sideline.radio.MainActivity"

/** The extra [playIntent] puts the broadcast on, which MainActivity reads. */
const val EXTRA_CONTENT_UID = "app.sideline.radio.CONTENT_UID"

/** Set on [openPlayerIntent], which MainActivity reads. */
const val EXTRA_OPEN_PLAYER = "app.sideline.radio.OPEN_PLAYER"

/** The extra [showGameIntent] puts the game's broadcast on, which MainActivity reads. */
const val EXTRA_SHOWN_GAME = "app.sideline.radio.SHOWN_GAME"

// Each intent below has data of its own: extras do not tell two PendingIntents apart.

/** Opens the app on the player, for the media session's notification and lock screen card. */
fun openPlayerIntent(context: Context): Intent = appIntent(context)
    .setData(Uri.fromParts("sideline-player", "open", null))
    .putExtra(EXTRA_OPEN_PLAYER, true)

/** Opens the app on the game [contentUid] without starting its audio, for a followed game's card. */
fun showGameIntent(context: Context, contentUid: String): Intent = appIntent(context)
    .setData(Uri.fromParts("sideline-game", contentUid, null))
    .putExtra(EXTRA_SHOWN_GAME, contentUid)

/** Opens the app and starts the broadcast [contentUid], for a home screen widget row or a reminder. */
fun playIntent(context: Context, contentUid: String): Intent = appIntent(context).putExtra(EXTRA_CONTENT_UID, contentUid)

private fun appIntent(context: Context): Intent = Intent().setClassName(context, MAIN_ACTIVITY)
    // Started from outside an activity, as PendingIntent.getActivity requires.
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
