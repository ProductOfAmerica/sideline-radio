package app.sideline.radio.rules

/** What Android's installer told the app about the install session [session]. Nothing else in the message counts, whatever it holds. */
data class InstallMessage(val session: Int, val status: InstallStatus)

/** How a session goes: PackageInstaller's STATUS_ constants, which this module cannot name. */
enum class InstallStatus { AsksListener, Installed, Failed, Blocked, Aborted, Invalid, Conflict, NoRoom, Incompatible, TimedOut }

/** What this message changes for the update in its session; null for nothing. An install is known by the version that runs next, not from here. */
fun InstallMessage.event(): UpdateEvent? = when (status) {
    InstallStatus.Installed -> null

    InstallStatus.AsksListener, InstallStatus.Failed, InstallStatus.Blocked, InstallStatus.Aborted, InstallStatus.Invalid,
    InstallStatus.Conflict, InstallStatus.NoRoom, InstallStatus.Incompatible, InstallStatus.TimedOut,
    -> UpdateEvent.Refused(session, UpdateFailure.Unexplained)
}
