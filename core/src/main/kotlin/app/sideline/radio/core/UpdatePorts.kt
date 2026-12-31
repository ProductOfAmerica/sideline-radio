package app.sideline.radio.core

import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.rules.PackageFacts
import app.sideline.radio.rules.UpdateFailure
import kotlinx.coroutines.flow.Flow

// Where an update of the app reaches the network and the device, as Updating carries it out.

/** The ports an update is carried out through. [Updating] calls them from coroutines of its scope, one call at a time unless a port says otherwise. */
data class UpdatePorts(val releases: NewestRelease, val download: ApkDownload, val installer: ApkInstaller)

/** Thrown by a port that could not do its part of an update, because of [failure]. */
class UpdateStopped(val failure: UpdateFailure, cause: Throwable? = null) : Exception("$failure", cause)

/** What GitHub says of the newest release, asked at most once a day and kept on this device. */
interface NewestRelease {
    /** The release newer than this build, as last heard of; null while there is none. Never fails. */
    val newer: Flow<NewerRelease?>

    /** Asks GitHub now, whenever it last answered, and returns [newer] as that leaves it. Throws an IOException when no answer comes. */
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

/** Android's installer and package manager, for this app alone. */
interface ApkInstaller {
    /** Whether this copy can take a release's APK: it is signed with the releases' key, and nothing on the phone forbids installs from apps such as this one. */
    suspend fun takesReleases(): Boolean

    /** What Android reads of the copy installed. */
    suspend fun installed(): PackageFacts

    /** What Android reads of the downloaded APK, once it has verified its signature; null when it cannot read it. */
    suspend fun downloaded(): PackageFacts?

    /**
     * Gives up every session of this app's left from before, then writes the downloaded APK into a new one, which takes an APK
     * of this app's package only. Throws [UpdateStopped], the new session given up, with [UpdateFailure.Damaged] when the
     * file is gone, [UpdateFailure.NoRoom] or [UpdateFailure.Unexplained].
     */
    suspend fun write(): WrittenSession

    /**
     * Has Android install what [session] holds, which can end this process from this call on. What Android says of it
     * comes to [Updating.answered]. Does not suspend. Throws [UpdateStopped] when Android does not take it.
     */
    fun commit(session: Int)

    /** Gives up [session]. Neither suspends nor throws, and does nothing when Android no longer has it. */
    fun abandon(session: Int)

    /** Whether the app [packageName] came with the phone, as Android's own installer did, and is not this one. Neither suspends nor throws. */
    fun isAndroids(packageName: String): Boolean
}

/** An install session, and the APK in it: its bytes counted and hashed as they were written there. */
data class WrittenSession(val session: Int, val apk: ApkFile)
