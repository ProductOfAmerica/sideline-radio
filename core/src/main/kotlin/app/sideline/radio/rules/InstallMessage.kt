package app.sideline.radio.rules

/**
 * The actions of Android's screens that have the listener confirm an install, each PackageInstaller's under
 * android.content.pm.action: CONFIRM_PERMISSIONS on Android 8 and 9, CONFIRM_INSTALL since, and from Android 16 a second
 * question where the app's developer could not be checked.
 */
private val CONFIRM_ACTIONS = listOf("CONFIRM_INSTALL", "CONFIRM_PERMISSIONS", "CONFIRM_DEVELOPER_VERIFICATION").map { name -> "android.content.pm.action.$name" }

/**
 * What Android's installer told the app about the install session [session]. When it asks the listener, [action] and
 * [packageName] are those of the screen it wants opened. Nothing else of a message counts, whatever it holds, nor does
 * anything in it say what the listener asked for.
 */
data class InstallMessage(val session: Int, val status: InstallStatus, val action: String? = null, val packageName: String? = null)

/**
 * How a session goes: PackageInstaller's STATUS_ constants, which this module cannot name, with STATUS_FAILURE_ABORTED told
 * apart by what else comes with it.
 */
enum class InstallStatus {
    AsksListener,
    Installed,
    Failed,
    Blocked,

    /** Aborted, and nothing says why: most often the listener said no, or the app gave the session up. */
    Aborted,

    /** Aborted by a check of the phone's own, such as Play Protect. */
    RefusedByCheck,

    /** Aborted because Google does not know the app's developer. */
    DeveloperUnregistered,

    /** Aborted because that could not be found out, as with no connection. */
    DeveloperUnchecked,
    Invalid,
    Conflict,
    NoRoom,
    Incompatible,
    TimedOut,
}

/** A screen of Android's on which the listener confirms an install: what of a message may be opened, and all of it that is. */
data class ConfirmScreen(val action: String, val packageName: String)

/**
 * What this message changes for the update in its session; null for nothing. Only a question of Android's is opened, and
 * only in an app that came with the phone, as [isSystemApp] tells, and is not this one, [own]: no screen of the app's own
 * that others cannot reach, nor any of an app the listener installed.
 */
fun InstallMessage.event(own: String, isSystemApp: (String) -> Boolean): UpdateEvent? = when (status) {
    // The version that runs next is the proof, and by then this process is gone.
    InstallStatus.Installed -> null

    InstallStatus.AsksListener -> confirmScreen(own, isSystemApp)?.let { screen -> UpdateEvent.Asked(session, screen) } ?: UpdateEvent.Refused(session, UpdateFailure.Unexplained)

    InstallStatus.Aborted -> UpdateEvent.Declined(session)

    InstallStatus.Blocked, InstallStatus.RefusedByCheck -> UpdateEvent.Refused(session, UpdateFailure.Blocked)

    InstallStatus.DeveloperUnregistered -> UpdateEvent.Refused(session, UpdateFailure.DeveloperUnregistered)

    InstallStatus.Conflict -> UpdateEvent.Refused(session, UpdateFailure.AnotherKey)

    InstallStatus.Invalid -> UpdateEvent.Refused(session, UpdateFailure.NotVerified)

    InstallStatus.Incompatible -> UpdateEvent.Refused(session, UpdateFailure.NotForThisPhone)

    InstallStatus.NoRoom -> UpdateEvent.Refused(session, UpdateFailure.NoRoom)

    InstallStatus.Failed, InstallStatus.TimedOut, InstallStatus.DeveloperUnchecked -> UpdateEvent.Refused(session, UpdateFailure.Unexplained)
}

private fun InstallMessage.confirmScreen(own: String, isSystemApp: (String) -> Boolean): ConfirmScreen? {
    val asked = action?.takeIf { action -> action in CONFIRM_ACTIONS } ?: return null
    val installer = packageName?.takeIf { name -> name != own && isSystemApp(name) } ?: return null
    return ConfirmScreen(action = asked, packageName = installer)
}
