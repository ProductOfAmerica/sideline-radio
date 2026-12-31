package app.sideline.radio.rules

/** Why an update of the app ended with nothing installed. */
enum class UpdateFailure {
    /** The download did not come, or not to its end. */
    Unreachable,

    /** What came is not as long as GitHub says, or its digest is another. */
    Damaged,

    /** The APK is not this app's, not signed as the copy installed is, or not the version its release is named for. */
    NotVerified,

    /** The APK came undamaged, and Android cannot install it on this phone. */
    NotForThisPhone,

    /** The phone's storage had no room for it. */
    NoRoom,

    /** A protection of the phone's stopped it: Samsung's Auto Blocker, Play Protect, a policy. */
    Blocked,

    /** Google has Android refuse apps whose developer is not registered with it, as this one's is not. */
    DeveloperUnregistered,

    /** Android says it conflicts with what is installed, which is another signing key. */
    AnotherKey,

    /** Anything else. */
    Unexplained,
}

/** What happened, in the listener's words, and what to do first where another try needs it, or that there is nothing to do. */
fun UpdateFailure.words(): String = when (this) {
    UpdateFailure.Unreachable -> "It could not be downloaded."
    UpdateFailure.Damaged -> "The download was damaged."
    UpdateFailure.NotVerified -> "It did not pass the safety checks. There is nothing to do until the next version."
    UpdateFailure.NotForThisPhone -> "It cannot be installed on this phone."
    UpdateFailure.NoRoom -> "This phone has too little free space for it. Free some first."
    UpdateFailure.Blocked -> "A protection on this phone blocked it, such as Play Protect. On a Samsung phone, Auto Blocker blocks it for as long as it is on."
    UpdateFailure.DeveloperUnregistered -> "Google blocks it, because the developer of Sideline Radio is not registered with Google. Trying again will not help."
    UpdateFailure.AnotherKey -> "Android will not put it in place of the copy on this phone, because the two are signed with different keys. Trying again will not help."
    UpdateFailure.Unexplained -> "Android did not install it."
}

/** Whether the same update may well go through at another try. */
fun UpdateFailure.mayPassNextTime(): Boolean = when (this) {
    UpdateFailure.Unreachable, UpdateFailure.Damaged, UpdateFailure.NoRoom, UpdateFailure.Blocked, UpdateFailure.Unexplained -> true
    UpdateFailure.NotVerified, UpdateFailure.NotForThisPhone, UpdateFailure.DeveloperUnregistered, UpdateFailure.AnotherKey -> false
}

/**
 * Whether the release page is a way on. Never after a check refused the APK: installing that same file by hand would undo
 * the check. Nor where a browser would meet the same obstacle.
 */
fun UpdateFailure.leadsToReleasePage(): Boolean = when (this) {
    UpdateFailure.Unreachable, UpdateFailure.Damaged, UpdateFailure.Unexplained -> true

    UpdateFailure.NotVerified, UpdateFailure.NotForThisPhone, UpdateFailure.NoRoom,
    UpdateFailure.Blocked, UpdateFailure.DeveloperUnregistered, UpdateFailure.AnotherKey,
    -> false
}
