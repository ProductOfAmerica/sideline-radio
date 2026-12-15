package app.sideline.radio.data

import android.text.Html
import app.sideline.radio.data.api.ContentItem

/** The description as plain text, one paragraph per line. Null when there is none or it only repeats the title. */
fun ContentItem.plainDescription(): String? {
    val html = description ?: return null
    val text = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT).toString()
        // The API's &nbsp; would stop lines from wrapping at that space.
        .replace(oldChar = Char(0xA0), newChar = ' ')
        .lines()
        .map(String::trim)
        .filter(String::isNotEmpty)
        .joinToString("\n")
    return text.takeIf { it.isNotEmpty() && it != title?.trim() }
}
