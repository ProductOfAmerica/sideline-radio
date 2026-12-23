package app.sideline.radio.rules

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** A release's numbers as its tag ("v0.7.0") and a build's version name ("0.7.0", "0.7.0-3-gabc123") begin. */
private val NUMBERS = Regex("""v?(\d{1,9})\.(\d{1,9})\.(\d{1,9})(-.*)?""")

/** The numbers of a build made with no release tag in reach, which may be older or newer than any release. */
private val UNTAGGED = listOf(0, 0, 0)

private val ASK_EVERY = 1.days

/**
 * Whether GitHub, last asked for the newest release at [askedAt] (null for never), is asked again at [now]. A time ahead
 * of [now] was written by a clock since set back, and would hold the next ask off for as long, so it asks again.
 */
fun releaseAskDue(askedAt: Instant?, now: Instant): Boolean = askedAt == null || now < askedAt || now - askedAt >= ASK_EVERY

/** The newest release's tag in [answer], GitHub's "latest release" JSON; null for an answer that names none. */
// Null for an odd answer, which says nothing to the listener.
@Suppress("NullForError")
fun releaseTag(answer: String): String? {
    val json = try {
        Json.parseToJsonElement(answer)
    } catch (_: SerializationException) {
        return null
    }
    val tag = (json as? JsonObject)?.get("tag_name") as? JsonPrimitive
    return tag?.takeIf { it.isString }?.content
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

private fun numbers(name: String): List<Int>? = NUMBERS.matchEntire(name)?.groupValues?.subList(fromIndex = 1, toIndex = 4)?.map(String::toInt)
