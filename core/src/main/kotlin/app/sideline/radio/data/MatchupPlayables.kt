package app.sideline.radio.data

import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.rules.Playable
import kotlin.time.Instant

/**
 * What playing this row at [now] plays, or null when there is nothing to play yet: the API lists
 * no stream, or the broadcast has not opened. A row's status dates from when it was listed, so
 * a row not open when listed plays once it has opened.
 */
fun Matchup.playableAt(now: Instant): Playable? = if (opensAfter(status, now)) null else toPlayable()

/** What playing [crew], one of [Matchup.crews], at [now] plays: as [playableAt], under this row's title and sport. */
fun Matchup.playableAt(crew: Crew, now: Instant): Playable? = if (opensAfter(crew.status, now)) null else playable(row = this, broadcast = crew, artworkUrl = crew.school?.logoUrl, color = crew.school?.color)

/**
 * Null when the API lists no stream for the broadcast. A row listed as not open yet plays as
 * live whatever the time, so a tap goes through [playableAt]; this is for rows known to be open, and replays.
 */
fun Matchup.toPlayable(): Playable? = playable(
    row = this,
    // The row's own broadcast is one of its game's crews, as the crew switch offers it.
    broadcast = Crew(id = id, label = crew, school = school, status = status, streamUrl = streamUrl),
    artworkUrl = home.logoUrl,
    color = school?.color,
)

private fun opensAfter(status: BroadcastStatus, now: Instant): Boolean = when (status) {
    is BroadcastStatus.StartsAt -> status.opens > now

    is BroadcastStatus.UntimedNotOpen -> status.opens > now

    // A finished game's broadcast stays open as listed: its station may be on air after the game, or gone.
    is BroadcastStatus.Pregame, is BroadcastStatus.UntimedOpen, is BroadcastStatus.OnAir, is BroadcastStatus.Final, is BroadcastStatus.Replay -> false
}

/** [broadcast] of [row]'s game, the row's own or one of its crews, shown with [artworkUrl] and [color]. */
private fun playable(row: Matchup, broadcast: Crew, artworkUrl: String?, color: ArgbColor?): Playable? {
    val url = broadcast.streamUrl ?: return null
    val status = broadcast.status
    val (isLive, endsAt) = liveAndEnd(status)
    val startsAt = when (status) {
        is BroadcastStatus.NotStarted -> shownStart(status)

        // With no start known, the player counts it on air from when it plays, as a broadcast with no game.
        is BroadcastStatus.Untimed, is BroadcastStatus.OnAir, is BroadcastStatus.Final, is BroadcastStatus.Replay -> null
    }
    val gameOver = when (status) {
        is BroadcastStatus.Final -> true
        is BroadcastStatus.OnAir, is BroadcastStatus.NotStarted, is BroadcastStatus.Untimed, is BroadcastStatus.Replay -> false
    }
    // A replay crew's is its game's, as its row names it.
    val description = when (status) {
        is BroadcastStatus.Replay -> row.replayDescription(color)
        is BroadcastStatus.OnAir, is BroadcastStatus.Final, is BroadcastStatus.NotStarted, is BroadcastStatus.Untimed -> null
    }
    return Playable(
        id = broadcast.id,
        streamUrl = url,
        // As the rows word them: "Iowa v Liberty", "Men's basketball".
        title = row.away?.let { away -> "${row.home.name.orEmpty()} v ${away.name}" } ?: row.title,
        // With no sport, whose broadcast it is, as the player's page words a show.
        subtitle = row.genderedSport?.label ?: row.sport ?: broadcast.school?.name,
        artworkUrl = artworkUrl,
        isLive = isLive,
        description = description,
        endsAt = endsAt,
        startsAt = startsAt,
        gameOver = gameOver,
        color = color,
        feedKey = row.feedKey.takeIf { isLive },
        crests = row.crests(),
    )
}

/** Whether a broadcast of [status] plays live, and its scheduled end when the API gave one. */
private fun liveAndEnd(status: BroadcastStatus): Pair<Boolean, Instant?> = when (status) {
    is BroadcastStatus.OnAir -> true to status.endsAt
    is BroadcastStatus.Final -> true to status.endsAt
    is BroadcastStatus.StartsAt -> true to status.endsAt
    is BroadcastStatus.Pregame -> true to status.endsAt
    is BroadcastStatus.UntimedNotOpen -> true to status.endsAt
    is BroadcastStatus.UntimedOpen -> true to status.endsAt
    is BroadcastStatus.Replay -> false to null
}
