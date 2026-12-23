package app.sideline.radio.data

import app.sideline.radio.data.api.ArgbColor
import kotlinx.serialization.Serializable

/**
 * One team on a broadcast's picture outside the app: its logo and its [color], or, where the list it came from gave
 * none, the [schoolId] the school list gives its color by ([schoolColors]).
 */
@Serializable
data class Crest(val logoUrl: String?, val color: ArgbColor? = null, val schoolId: Int? = null)

/** The teams a broadcast's picture shows: [away] over [home] for a game, [home] alone for a broadcast with no opponent. */
@Serializable
data class Crests(val home: Crest, val away: Crest? = null)

/** This row's teams, its school's color its home side's; null when neither has a logo, which leaves no picture to make. */
fun Matchup.crests(): Crests? = crestsOf(
    home = Crest(home.logoUrl, school?.color, home.schoolId),
    away = away?.let { Crest(it.logoUrl, schoolOf(it)?.color, it.schoolId) },
)

/** As [Matchup.crests], from what is kept of a replay. One kept before its teams had colors tones the home side as it played. */
fun ListenedItem.Replay.crests(): Crests? = crestsOf(
    home = Crest(home.logoUrl, home.color ?: color, home.schoolId),
    away = away?.let { Crest(it.logoUrl, it.color, it.schoolId) },
)

private fun crestsOf(home: Crest, away: Crest?): Crests? = Crests(home, away).takeIf { home.logoUrl != null || away?.logoUrl != null }
