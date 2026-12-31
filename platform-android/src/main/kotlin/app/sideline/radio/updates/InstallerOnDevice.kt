package app.sideline.radio.updates

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import androidx.core.content.pm.PackageInfoCompat
import app.sideline.radio.core.ApkInstaller
import app.sideline.radio.core.UpdateStopped
import app.sideline.radio.core.WrittenSession
import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.PackageFacts
import app.sideline.radio.rules.UpdateFailure
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest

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

/**
 * Android's installer and package manager, for this app and the APK downloaded to [apk]. [releaseSigner] is the SHA-256, in
 * hex, of the certificate the releases are signed with.
 */
class InstallerOnDevice(private val context: Context, private val apk: File, private val releaseSigner: String, private val ioDispatcher: CoroutineDispatcher) : ApkInstaller {
    private val packages: PackageManager get() = context.packageManager
    private val installer get() = packages.packageInstaller

    override suspend fun takesReleases(): Boolean = withContext(ioDispatcher) {
        val users = context.getSystemService(UserManager::class.java)
        installed().signers == setOf(releaseSigner) && INSTALL_RESTRICTIONS.none { restriction -> users.hasUserRestriction(restriction) }
    }

    override suspend fun installed(): PackageFacts = withContext(ioDispatcher) { packages.getPackageInfo(context.packageName, WITH_SIGNERS).facts() }

    override suspend fun downloaded(): PackageFacts? = withContext(ioDispatcher) { packages.getPackageArchiveInfo(apk.path, WITH_SIGNERS)?.facts() }

    override suspend fun write(): WrittenSession = withContext(ioDispatcher) {
        installer.mySessions.forEach { left -> abandon(left.sessionId) }
        val session = orUnexplained { orNoRoom { installer.createSession(sessionParameters()) } }
        var written: ApkFile? = null
        try {
            written = orUnexplained { orNoRoom { fill(session) } }
            WrittenSession(session, written)
        } finally {
            if (written == null) abandon(session)
        }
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

    override fun isAndroids(packageName: String): Boolean {
        if (packageName == context.packageName) return false
        return try {
            packages.getApplicationInfo(packageName, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
        } catch (_: PackageManager.NameNotFoundException) {
            // Not there, or not to be seen from here (the manifest's queries): then it is not trusted either.
            false
        }
    }

    private fun sessionParameters(): SessionParams = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
        // Android then refuses an APK of any other package. It would take one for a new app, with no signer to compare it with.
        setAppPackageName(context.packageName)
        setSize(apk.length())
        // For an update of the app that asks, these versions may leave the question out. They may ask all the same.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(SessionParams.USER_ACTION_NOT_REQUIRED)
    }

    private suspend fun fill(session: Int): ApkFile = installer.openSession(session).use { open ->
        open.openWrite(NAME_IN_SESSION, 0, apk.length()).use { out -> copyApk(out).also { open.fsync(out) } }
    }

    private suspend fun copyApk(out: OutputStream): ApkFile = try {
        apk.inputStream().use { source -> source.copyCounted(out, most = apk.length()) }
    } catch (gone: IOException) {
        // Android clears an app's cache when it needs the room.
        throw UpdateStopped(UpdateFailure.Damaged, gone)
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

/** What [ask] asks of Android, whose refusals of a session name nothing the listener could act on. */
private inline fun <T> orUnexplained(ask: () -> T): T = try {
    ask()
} catch (refused: IOException) {
    throw UpdateStopped(UpdateFailure.Unexplained, refused)
} catch (refused: SecurityException) {
    throw UpdateStopped(UpdateFailure.Unexplained, refused)
} catch (refused: IllegalStateException) {
    throw UpdateStopped(UpdateFailure.Unexplained, refused)
}

// The field GET_SIGNATURES fills.
@Suppress("DEPRECATION")
private fun PackageInfo.facts(): PackageFacts = PackageFacts(packageName, PackageInfoCompat.getLongVersionCode(this), signers = signatures.orEmpty().map { signer -> sha256(signer.toByteArray()) }.toSet())

private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
