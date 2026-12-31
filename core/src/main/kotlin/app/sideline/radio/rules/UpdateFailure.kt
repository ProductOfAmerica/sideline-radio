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

    /** Anything else. */
    Unexplained,
}

/** What happened, in the listener's words. */
fun UpdateFailure.sentence(): String = when (this) {
    UpdateFailure.Unreachable -> "It could not be downloaded."
    UpdateFailure.Damaged -> "The download arrived damaged."
    UpdateFailure.NotVerified -> "It did not pass the app's safety check. There is nothing to do until the next version."
    UpdateFailure.NotForThisPhone -> "It cannot be installed on this phone."
    UpdateFailure.NoRoom -> "This phone has too little free space for it."
    UpdateFailure.Unexplained -> "Android did not install it."
}

/** Whether the same update may well go through at another try. */
fun UpdateFailure.mayPassNextTime(): Boolean = when (this) {
    UpdateFailure.Unreachable, UpdateFailure.Damaged, UpdateFailure.NoRoom, UpdateFailure.Unexplained -> true
    UpdateFailure.NotVerified, UpdateFailure.NotForThisPhone -> false
}

/**
 * Whether the release page is a way on. Never after a check refused the APK: installing that same file by hand would undo
 * the check. Nor where a browser would meet the same obstacle.
 */
fun UpdateFailure.leadsToReleasePage(): Boolean = when (this) {
    UpdateFailure.Unreachable, UpdateFailure.Damaged, UpdateFailure.Unexplained -> true
    UpdateFailure.NotVerified, UpdateFailure.NotForThisPhone, UpdateFailure.NoRoom -> false
}
