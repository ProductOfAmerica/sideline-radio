package app.sideline.radio.ui.settings

import java.net.URLEncoder

private const val NEW_ISSUE = "https://github.com/ProductOfAmerica/sideline-radio/issues/new"

/**
 * The page that opens a new issue with its text begun: the question, then the app's [version], [android]'s and the phone's
 * [model]. Nothing is sent until the listener submits it there.
 */
internal fun reportUrl(version: String, android: String, model: String): String {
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
    // URLEncoder writes a form's "+" for a space; "%20" is a space in any address.
    return "$NEW_ISSUE?body=${URLEncoder.encode(body, "UTF-8").replace(oldValue = "+", newValue = "%20")}"
}
