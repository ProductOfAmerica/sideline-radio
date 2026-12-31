package app.sideline.radio.core

import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.rules.PackageFacts
import app.sideline.radio.rules.UpdateFailure
import kotlinx.coroutines.flow.Flow

// Where an update of the app reaches the network and the device, as Updating carries it out.

/** The ports an update is carried out through. [Updating] runs no two downloads or installs at once; the rest it calls at any time, from any coroutine. */
data class UpdatePorts(val releases: NewestRelease, val download: ApkDownload, val installer: ApkInstaller)

/** Thrown by a port that could not do its part of an update, because of [failure]. */
class UpdateStopped(val failure: UpdateFailure, cause: Throwable? = null) : Exception("$failure", cause)

/** What GitHub says of the newest release, asked at most once a day and kept on this device. */
interface NewestRelease {
    /** The release newer than this build, as last heard of, whether or not this copy can install it: a screen reads [Updating.newer]. Null while there is none. Never fails. */
    val newerPublished: Flow<NewerRelease?>

    /** Asks GitHub now, whenever it last answered, and returns [newerPublished] as that leaves it. Throws an IOException when no answer comes. */
    suspend fun askAgain(): NewerRelease?
}

/** The downloaded APK: one file, in a place of the app's own that no other app can read or change. */
interface ApkDownload {
    /**
     * Downloads the APK of [version] in place of any file there, and tells [onBytes] how much of it has come. Returns once
     * it is there whole: as long as [expected], with its digest. On any other end, a cancel included, no file is left. Throws
     * [UpdateStopped] with [UpdateFailure.Unreachable], [UpdateFailure.Damaged] or [UpdateFailure.NoRoom].
     */
    suspend fun fetch(version: String, expected: ApkFile, onBytes: (Long) -> Unit)

    /** Deletes the file, if there is one. */
    suspend fun delete()
}

/**
 * Android's installer and package manager, for this app alone. An install session is Android's own copy of an APK, which it
 * installs once the session is committed. The calls that suspend move off the caller's thread; the others return at once.
 */
interface ApkInstaller {
    /** This app's package name. */
    val ownPackage: String

    /** Whether the phone forbids installs from apps such as this one, as a work or parental policy does and Advanced Protection. */
    fun installsForbidden(): Boolean

    /** What Android reads of the copy installed. */
    suspend fun installed(): PackageFacts

    /** What Android reads of the downloaded APK, once it has verified its signature; null when it cannot read it. */
    suspend fun downloaded(): PackageFacts?

    /** The sessions of this app's that Android still has, of an earlier process too. */
    fun sessions(): List<Int>

    /** Opens a session with room for the downloaded APK, which takes an APK of this app's package only. Throws [UpdateStopped] with [UpdateFailure.NoRoom] or [UpdateFailure.Unexplained]. */
    suspend fun open(): Int

    /**
     * Writes the downloaded APK into [session], and returns what was written there, counted and hashed on its way in. Throws
     * [UpdateStopped] with [UpdateFailure.Damaged] when the file is gone, [UpdateFailure.NoRoom] or [UpdateFailure.Unexplained].
     */
    suspend fun write(session: Int): ApkFile

    /**
     * Has Android install what [session] holds, which can end this process from this call on. What Android says of it comes
     * to [Updating.answered]. Throws [UpdateStopped] when Android does not take it.
     */
    fun commit(session: Int)

    /**
     * Gives up [session], of which Android then says that it was aborted if it had been committed. Does nothing when Android
     * no longer has it, or has begun to install it.
     */
    fun abandon(session: Int)

    /** Whether the app [packageName] came with the phone, as Android's own installer did. */
    fun isSystemApp(packageName: String): Boolean
}
