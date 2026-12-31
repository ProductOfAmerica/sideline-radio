package app.sideline.radio.updates

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import app.sideline.radio.core.ApkInstaller
import app.sideline.radio.core.UpdateStopped
import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.PackageFacts
import app.sideline.radio.rules.UpdateFailure
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest

private const val TAG = "SidelineUpdate"

/** What the APK is called in its session, where it is the only file. */
private const val NAME_IN_SESSION = "base.apk"

/** What keeps a phone from installing an app that no store gave it: a work or parental policy, and Advanced Protection the last. Android before 10 knows no such last one, and answers that it is not set. */
private val INSTALL_RESTRICTIONS = listOf(UserManager.DISALLOW_INSTALL_APPS, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)

/**
 * The signers of an APK file and of an installed app alike, on every version: with GET_SIGNING_CERTIFICATES alone, Android
 * 9, 10 and the first 13 read none from a file. Of a key since replaced by another it gives the first on both sides, so the
 * two still compare. See PackageManager.getPackageArchiveInfo in AOSP's android-10.0.0_r47 and android-13.0.0_r1.
 */
// Its replacement is the flag above that reads none.
@Suppress("DEPRECATION")
private const val WITH_SIGNERS = PackageManager.GET_SIGNATURES

/** Android's installer and package manager, for this app and the APK downloaded to [apk]. */
class InstallerOnDevice(private val context: Context, private val apk: File, private val ioDispatcher: CoroutineDispatcher) : ApkInstaller {
    override val ownPackage: String = context.packageName

    private val packages: PackageManager get() = context.packageManager
    private val installer: PackageInstaller get() = packages.packageInstaller

    override fun installsForbidden(): Boolean {
        val users = context.getSystemService(UserManager::class.java)
        return INSTALL_RESTRICTIONS.any { restriction -> users.hasUserRestriction(restriction) }
    }

    override suspend fun installed(): PackageFacts = withContext(ioDispatcher) { packages.getPackageInfo(ownPackage, WITH_SIGNERS).facts() }

    override suspend fun downloaded(): PackageFacts? = withContext(ioDispatcher) { packages.getPackageArchiveInfo(apk.path, WITH_SIGNERS)?.facts() }

    override fun sessions(): List<Int> = installer.mySessions.map { session -> session.sessionId }

    override suspend fun open(): Int = withContext(ioDispatcher) { orUnexplained { orNoRoom { installer.createSession(sessionFor(ownPackage, apk.length())) } } }

    override suspend fun write(session: Int): ApkFile = withContext(ioDispatcher) {
        orUnexplained { orNoRoom { installer.openSession(session).use { open -> open.take(apk) } } }
    }

    override fun commit(session: Int) = orUnexplained {
        installer.openSession(session).use { open -> open.commit(statusSender(session)) }
    }

    override fun abandon(session: Int) {
        try {
            installer.abandonSession(session)
        } catch (_: SecurityException) {
            // Android no longer has it.
        }
    }

    override fun isSystemApp(packageName: String): Boolean = try {
        packages.getApplicationInfo(packageName, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
    } catch (_: PackageManager.NameNotFoundException) {
        // Not there, or not to be seen from here (the manifest's queries): then it is not trusted either.
        false
    }

    /**
     * Where Android says how [session] goes, more than once: to [UpdateReceiver] by name, which no other app can reach. The
     * app's only mutable PendingIntent: Android writes what it says into it, and since this app's targetSdk commit() throws
     * on an immutable one.
     */
    private fun statusSender(session: Int): IntentSender = PendingIntent.getBroadcast(context, session, Intent(context, UpdateReceiver::class.java), statusFlags(Build.VERSION.SDK_INT)).intentSender
}

/** The flags of the PendingIntent for an installer's status on Android [sdk]: mutable, which is said from 31 and was the rule before. */
internal fun statusFlags(sdk: Int): Int = PendingIntent.FLAG_UPDATE_CURRENT or if (sdk >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0

/** What a session for an APK of [bytes] is opened with. */
private fun sessionFor(packageName: String, bytes: Long): SessionParams = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
    // Android then refuses an APK of any other package. It would take one for a new app, with no signer to compare it with.
    setAppPackageName(packageName)
    setSize(bytes)
    // For an update of the very app that asks, these versions may leave the question out. They may ask all the same.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(SessionParams.USER_ACTION_NOT_REQUIRED)
}

/** Writes [apk] into this session, whole and onto the disk. */
private suspend fun PackageInstaller.Session.take(apk: File): ApkFile = openWrite(NAME_IN_SESSION, 0, apk.length()).use { out ->
    copyOf(apk, out).also { fsync(out) }
}

private suspend fun copyOf(apk: File, out: OutputStream): ApkFile = try {
    apk.inputStream().use { source -> source.copyCounted(out, most = apk.length()) }
} catch (gone: IOException) {
    // Android clears an app's cache when it needs the room.
    throw UpdateStopped(UpdateFailure.Damaged, gone)
}

/** What [ask] asks of Android, whose refusals of a session name nothing the listener could act on: they go to the log. */
private inline fun <T> orUnexplained(ask: () -> T): T = try {
    ask()
} catch (refused: IOException) {
    throw unexplained(refused)
} catch (refused: SecurityException) {
    throw unexplained(refused)
} catch (refused: IllegalStateException) {
    throw unexplained(refused)
}

private fun unexplained(refused: Exception): UpdateStopped {
    Log.w(TAG, "Android refused the update's session", refused)
    return UpdateStopped(UpdateFailure.Unexplained, refused)
}

// The field GET_SIGNATURES fills.
@Suppress("DEPRECATION")
private fun PackageInfo.facts(): PackageFacts = PackageFacts(packageName, PackageInfoCompat.getLongVersionCode(this), signers = signatures.orEmpty().map { signer -> sha256(signer.toByteArray()) }.toSet())

private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
