package app.sideline.radio.ui.components

import app.sideline.radio.data.Chip
import app.sideline.radio.data.conferenceOf
import app.sideline.radio.data.sportOf

private const val SPORT = "sport:"
private const val CONFERENCE = "conference:"

/** A chosen chip as saved state keeps it, its kind and the API's key; null for none chosen. */
internal val Chip?.savedName: String?
    get() = when (this) {
        null -> null
        is Chip.SportChip -> SPORT + sport.key
        is Chip.ConferenceChip -> CONFERENCE + conference.key
    }

/** The chip [savedName] kept as [name]; null for none, and for a key the app no longer lists. */
internal fun savedChip(name: String?): Chip? = when {
    name == null -> null
    name.startsWith(SPORT) -> sportOf(name.removePrefix(SPORT))?.let(Chip::SportChip)
    else -> conferenceOf(name.removePrefix(CONFERENCE))?.let(Chip::ConferenceChip)
}
