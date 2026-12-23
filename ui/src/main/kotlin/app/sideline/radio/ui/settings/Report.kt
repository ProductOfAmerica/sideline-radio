package app.sideline.radio.ui.settings

import app.sideline.radio.rules.Crash
import app.sideline.radio.rules.linkEncoded
import kotlin.time.Instant

private const val NEW_ISSUE = "https://github.com/ProductOfAmerica/sideline-radio/issues/new"

/**
 * The page that opens a new issue with its text begun: the question, then the app's [version], [android]'s and the phone's
 * [model], and the last [crash] while there is one. Nothing is sent until the listener submits it there.
 */
internal fun reportUrl(version: String, android: String, model: String, crash: Crash?): String {
    // The empty lines are where the listener writes.
    val body = """
        |What happened, and what did you expect?
        |
        |
        |
        |Sideline Radio $version
        |Android $android
        |Model: $model
    """.trimMargin()
    return "$NEW_ISSUE?body=${linkEncoded(body + crash?.let(::section).orEmpty())}"
}

/** The crash under the rest, its trace as code; its time is in UTC, to the second. */
private fun section(crash: Crash): String {
    val at = Instant.fromEpochSeconds(crash.at.epochSeconds)
    // The two empty ones leave an empty line after the model's.
    return listOf("", "", "Last crash: Sideline Radio ${crash.version}, $at", "```", crash.trace, "```").joinToString("\n")
}
