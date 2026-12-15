package app.sideline.radio

import android.content.Context
import android.content.Intent

/**
 * `:app`'s activity, named as the manifest names it: this module cannot name the class. Opened with
 * `Intent(context, MainActivity::class.java)` before, which makes the same component.
 */
const val MAIN_ACTIVITY = "app.sideline.radio.MainActivity"

/** The extra [playIntent] puts the broadcast on, which MainActivity reads. */
const val EXTRA_CONTENT_UID = "app.sideline.radio.CONTENT_UID"

/** Opens the app and starts the broadcast [contentUid], for a home screen widget row or a reminder. */
fun playIntent(context: Context, contentUid: String): Intent = Intent().setClassName(context, MAIN_ACTIVITY)
    .putExtra(EXTRA_CONTENT_UID, contentUid)
    // Started from outside an activity, as PendingIntent.getActivity requires.
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
