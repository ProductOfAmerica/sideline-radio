package app.sideline.radio.data.playoffs

import app.sideline.radio.data.scores.FASTCAST_JSON
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable

/**
 * The zone of ESPN's days: each of 5,819 football and basketball games of 2026 was on the schedule of its Pacific day,
 * one at midnight Eastern too (read 2026-12-31).
 */
internal val ESPN_ZONE: TimeZone = TimeZone.of("America/Los_Angeles")

/** Teams whose games ESPN lists whole: its dated scoreboard at [path], of its [group]. */
enum class EspnSchedule(val path: String, val group: Int) {
    Fbs(path = "football/college-football", group = 80),
    Fcs(path = "football/college-football", group = 81),
    MensBasketball(path = "basketball/mens-college-basketball", group = 50),
    WomensBasketball(path = "basketball/womens-college-basketball", group = 50),
}

/** One day of a [schedule], a [date] in [ESPN_ZONE]. */
data class EspnDay(val schedule: EspnSchedule, val date: LocalDate)

/**
 * A game as ESPN lists it: the names of its [teams] ("Georgia"), null for one not decided yet, and what ESPN says of it,
 * its [round] ("SEC Tournament - Quarterfinal"), null for most games of the season.
 */
data class EspnGame(val teams: List<String?>, val round: String?)

/** ESPN's schedule. Safe to call from any thread; a call stops when its coroutine is cancelled. */
fun interface EspnDays {
    /**
     * Every game of each of [days], without the days ESPN gave no answer for, or none that can be read. A list waits for
     * this, so one too slow is no answer. Throws nothing.
     */
    suspend fun games(days: Set<EspnDay>): Map<EspnDay, List<EspnGame>>
}

/** The games of a dated scoreboard, [json] as ESPN sends it. Throws a SerializationException when it is not one. */
fun espnGames(json: String): List<EspnGame> = FASTCAST_JSON.decodeFromString<ScoreboardJson>(json).events.flatMap(EventJson::competitions).map { game ->
    EspnGame(teams = game.competitors.map { side -> side.team.name }, round = game.notes.firstNotNullOfOrNull(NoteJson::headline))
}

// Only what is read. A team not decided has an id below zero and is called "TBD" (the CFP semifinals, 2026-12-31).

@Serializable
private data class ScoreboardJson(val events: List<EventJson>)

@Serializable
private data class EventJson(val competitions: List<CompetitionJson>)

@Serializable
private data class CompetitionJson(val competitors: List<CompetitorJson>, val notes: List<NoteJson> = emptyList())

@Serializable
private data class CompetitorJson(val team: TeamJson)

@Serializable
private data class TeamJson(val id: String, val location: String)

@Serializable
private data class NoteJson(val headline: String? = null)

private val TeamJson.name: String? get() = location.takeUnless { id.startsWith('-') }
