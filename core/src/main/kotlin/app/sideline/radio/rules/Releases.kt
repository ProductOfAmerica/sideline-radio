package app.sideline.radio.rules

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** The most an APK may weigh for the app to download it: over ten times today's, and under the mapping file's 76 MB beside it. */
const val MOST_APK_BYTES = 64L * 1024 * 1024

/** A release's numbers as its tag ("v0.7.0") and a build's version name ("0.7.0", "0.7.0-3-gabc123") begin. */
private val NUMBERS = Regex("""v?(\d{1,9})\.(\d{1,9})\.(\d{1,9})(-.*)?""")

/**
 * The tag of a release the app can update itself to: vX.Y.Z and nothing else, a minor and a patch of at most 999, and no
 * number written with a zero before it, as its APK's name and address are made of the numbers again.
 */
private val UPDATE_TAG = Regex("""v(0|[1-9]\d{0,3})\.(0|[1-9]\d{0,2})\.(0|[1-9]\d{0,2})""")

private const val CODES_IN_MAJOR = 1_000_000L
private const val CODES_IN_MINOR = 1_000L

private const val DIGEST_PREFIX = "sha256:"
private val SHA256 = Regex("[0-9a-f]{64}")

/** The numbers of a build made with no release tag in reach, which may be older or newer than any release. */
private val UNTAGGED = listOf(0, 0, 0)

private val ASK_EVERY = 1.days

/**
 * Whether GitHub, last asked for the newest release at [askedAt] (null for never), is asked again at [now]. A time ahead
 * of [now] was written by a clock since set back, and would hold the next ask off for as long, so it asks again.
 */
fun releaseAskDue(askedAt: Instant?, now: Instant): Boolean = askedAt == null || now < askedAt || now - askedAt >= ASK_EVERY

/** A release newer than this build: its [version], as "0.7.0", and its [apk], null when the app cannot update itself to it. */
data class NewerRelease(val version: String, val apk: ApkFile?)

/**
 * An APK's size in [bytes] and the SHA-256 of all of them in hex: as GitHub gives them for a release's, and as counted
 * where one is written. They tell a damaged file from a whole one, never who made it: whoever swaps the file on GitHub
 * swaps its digest with it.
 */
data class ApkFile(val bytes: Long, val sha256: String)

/** The newest release's tag in [answer], GitHub's "latest release" JSON; null for an answer that names none. */
fun releaseTag(answer: String): String? = releaseIn(answer)?.text("tag_name")

/**
 * The APK of the release in [answer], as GitHub describes it: the one file of exactly its APK's name ([apkName]), uploaded
 * whole. Null when there is no such file, or more than one, or when the tag ([versionCodeOf]), the size or the digest is
 * not one the app can go by ([apkFile]). The file's address in the answer is not read: it is made from the version.
 */
fun releaseApk(answer: String): ApkFile? {
    val release = releaseIn(answer) ?: return null
    val version = release.text("tag_name")?.takeIf { tag -> versionCodeOf(tag) != null }?.removePrefix("v") ?: return null
    val named = (release["assets"] as? JsonArray)?.asSequence().orEmpty().filterIsInstance<JsonObject>().filter { asset -> asset.text("name") == apkName(version) }
    val asset = named.singleOrNull()?.takeIf { asset -> asset.text("state") == "uploaded" } ?: return null
    val digest = asset.text("digest")?.takeIf { digest -> digest.startsWith(DIGEST_PREFIX) }
    return apkFile(bytes = (asset["size"] as? JsonPrimitive)?.takeUnless { size -> size.isString }?.longOrNull, sha256 = digest?.removePrefix(DIGEST_PREFIX))
}

/** [bytes] and [sha256], read from an answer or from what was kept of one, as a release's APK; null when either is missing or cannot be right. */
fun apkFile(bytes: Long?, sha256: String?): ApkFile? {
    val size = bytes?.takeIf { size -> size in 1..MOST_APK_BYTES } ?: return null
    return sha256?.takeIf(SHA256::matches)?.let { digest -> ApkFile(size, digest) }
}

/** The name [version]'s APK is published under, as sharedApk in app/build.gradle.kts and .github/workflows/release.yml give it. */
fun apkName(version: String): String = "SidelineRadio-$version.apk"

/**
 * The version code the build gives the release tagged [tag] (gitVersion in app/build.gradle.kts); null for a tag that is
 * not exactly vX.Y.Z with a minor and a patch of at most 999, or whose code is more than Android takes.
 */
fun versionCodeOf(tag: String): Long? {
    val (major, minor, patch) = UPDATE_TAG.matchEntire(tag)?.destructured ?: return null
    return (major.toLong() * CODES_IN_MAJOR + minor.toLong() * CODES_IN_MINOR + patch.toLong()).takeIf { code -> code <= Int.MAX_VALUE }
}

/**
 * The version, as "0.7.0", of the release tagged [tag] when it is newer than the build named [installed]; null when it is
 * not, as on a build ahead of every release, or when either cannot be read.
 */
fun newerRelease(tag: String?, installed: String): String? {
    val released = tag?.let(::numbers) ?: return null
    val built = numbers(installed)?.takeIf { it != UNTAGGED } ?: return null
    val order = compareValuesBy(a = released, b = built, { it[0] }, { it[1] }, { it[2] })
    return released.joinToString(".").takeIf { order > 0 }
}

/** The release page of [version], as [newerRelease] gives it. */
fun releasePage(version: String): String = "https://github.com/ProductOfAmerica/sideline-radio/releases/tag/v$version"

// Null for an odd answer, which says nothing to the listener.
@Suppress("NullForError")
private fun releaseIn(answer: String): JsonObject? = try {
    Json.parseToJsonElement(answer) as? JsonObject
} catch (_: SerializationException) {
    null
}

private fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.takeIf { value -> value.isString }?.content

private fun numbers(name: String): List<Int>? = NUMBERS.matchEntire(name)?.groupValues?.subList(fromIndex = 1, toIndex = 4)?.map(String::toInt)
