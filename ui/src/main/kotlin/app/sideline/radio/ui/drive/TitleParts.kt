package app.sideline.radio.ui.drive

/** The playing title in two parts: [lead], and the quieter [trail] after it, null when the title is not split. */
internal data class TitleParts(val lead: String, val trail: String?)

// The comma after a score: a team's name may hold a comma, but not one that follows a digit.
private val AFTER_SCORE = Regex("(?<=\\d), ")

/**
 * [title] split after the first side's score as the mockup draws a score ("Michigan 58, " then "Louisville 51"), when
 * [scored] says it carries one ("Michigan 58, Louisville 51"); any other title is all [TitleParts.lead].
 */
internal fun splitScoredTitle(title: String, scored: Boolean): TitleParts {
    val comma = if (scored) AFTER_SCORE.find(title) else null
    return if (comma == null) TitleParts(title, null) else TitleParts(title.substring(0, comma.range.last + 1), title.substring(comma.range.last + 1))
}
