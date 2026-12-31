package app.sideline.radio.rules

/** What Android reads of an APK or of an installed app: its package, its version code, and the SHA-256 of each certificate it is signed with, in hex; none when Android gives none. */
data class PackageFacts(val packageName: String, val versionCode: Long, val signers: Set<String>)

/**
 * Why [archive], the APK downloaded as [version], may not take the place of [installed], this copy of the app; null when it
 * may. Its signer is the proof of who made it, and no signer is no proof. [archive] is null when Android could not read the
 * file, whose digest was right.
 */
fun refusalOf(archive: PackageFacts?, installed: PackageFacts, version: String): UpdateFailure? {
    if (archive == null) return UpdateFailure.NotForThisPhone
    val ours = archive.packageName == installed.packageName && archive.signers.isNotEmpty() && archive.signers == installed.signers
    // Android itself takes a build of the same version code again, and an older release's APK can be put under a newer tag.
    val asNamed = archive.versionCode == versionCodeOf("v$version") && archive.versionCode > installed.versionCode
    return if (ours && asNamed) null else UpdateFailure.NotVerified
}
