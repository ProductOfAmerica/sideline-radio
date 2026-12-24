package app.sideline.radio.playback

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import androidx.core.app.NotificationManagerCompat
import androidx.media3.session.MediaSession

/** android.os.UserHandle.PER_USER_RANGE, which is hidden: an app's uids in two users of a phone differ by a multiple of it. */
private const val UIDS_PER_USER = 100_000

/** The permissions by which Android lets an app control any other's media. Only apps that come with the phone can hold them. */
private val MEDIA_CONTROL_PERMISSIONS = listOf(Manifest.permission.MEDIA_CONTENT_CONTROL, "android.permission.STATUS_BAR_SERVICE")

/**
 * Whether [controller] may connect to the media session, and so browse the library, which tells the listener's teams and
 * history: this app, Android, an app that holds a permission to control media, or one the listener lets read notifications.
 *
 * These are the controllers [MediaSession.ControllerInfo.isTrusted] is meant for. It is not asked, since it looks the
 * permissions up by a process id that Media3 can take from the controller's own request, and an app that names Android's
 * process there passes for one that holds them.
 */
internal fun Context.admits(controller: MediaSession.ControllerInfo): Boolean {
    val name = controller.packageName
    return mayConnect(controller.uid, ownUid = Process.myUid(), packageUid = packageManager.uidOf(name)) {
        MEDIA_CONTROL_PERMISSIONS.any { permission -> packageManager.checkPermission(permission, name) == PackageManager.PERMISSION_GRANTED } ||
            name in NotificationManagerCompat.getEnabledListenerPackages(this)
    }
}

/**
 * Whether a controller running as [uid] may connect to the session of the app running as [ownUid]. [packageUid] is the uid
 * of the package it names as its own, null when there is none by that name, and [controlsMedia] tells whether that package
 * may control media. The name counts only when it is the uid's: Media3 also passes on names it could not check.
 */
internal fun mayConnect(uid: Int, ownUid: Int, packageUid: Int?, controlsMedia: () -> Boolean): Boolean {
    // Negative on Android 8 for a controller of the platform's session, such as System UI: the name is all Android tells of it.
    val callerUid = if (uid < 0) packageUid else uid
    if (callerUid == null) return false
    if (callerUid == ownUid || callerUid == Process.SYSTEM_UID) return true
    // System UI can run as another user than this app.
    val namesItself = packageUid != null && packageUid % UIDS_PER_USER == callerUid % UIDS_PER_USER
    return namesItself && controlsMedia()
}

// Null when this app sees no package by that name: then only the controller's own uid can let it in.
@Suppress("NullForError")
private fun PackageManager.uidOf(packageName: String): Int? = try {
    getPackageUid(packageName, 0)
} catch (_: PackageManager.NameNotFoundException) {
    null
}
