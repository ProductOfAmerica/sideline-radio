package app.sideline.radio.core

import app.sideline.radio.data.Crests
import app.sideline.radio.data.LastLive
import app.sideline.radio.data.Listened
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.crests
import app.sideline.radio.data.inProgress
import java.io.IOException
import kotlin.time.Instant

/**
 * What a play button can resume: the [live] broadcast, when it is what was played last, and else the newest unfinished
 * replay or episode, [onDemand], which also stands in for a [live] one that is over.
 */
data class Resumable(val live: LastLive?, val onDemand: Listened?)

/** [Resumable] from what is kept: the last [live] broadcast and the [entries], the most recently played first. */
fun resumableOf(live: LastLive?, entries: List<Listened>): Resumable = Resumable(live, inProgress(entries).firstOrNull()?.entry)

/** What Android shows of the item a play button would resume, and what a car lists of a replay or episode left unfinished. */
data class ResumeCard(val id: String, val title: String?, val subtitle: String?, val artworkUrl: String?, val crests: Crests? = null)

/**
 * What a play button would resume at [now], as far as this device can tell with no request: a live broadcast until its
 * scheduled end. Null with nothing to resume.
 */
fun Resumable.card(now: Instant): ResumeCard? = live?.takeUnless { it.isOverAt(now) }?.card() ?: onDemand?.card()

/**
 * The item a play button resumes at [now], each looked up by [find]: the live broadcast while its record has it on air,
 * else the replay or episode. Null with nothing to play. A lookup that fails throws its IOException, so that nothing
 * else starts while the live broadcast may still be on.
 */
suspend fun resumed(kept: Resumable, now: Instant, find: suspend (id: String) -> Picked?): Picked? = kept.live?.let { last -> stillOnAir(last, now, find) }
    ?: kept.onDemand?.let { entry -> find(entry.id) }

/** This entry as a card shows it, from what is kept of it alone. */
fun Listened.card(): ResumeCard = when (val item = item) {
    is ListenedItem.Replay -> ResumeCard(
        id = id,
        // As the rows word a game.
        title = item.away?.let { away -> "${item.home.name.orEmpty()} v ${away.name.orEmpty()}" } ?: item.title,
        subtitle = item.sport,
        artworkUrl = item.home.logoUrl,
        crests = item.crests(),
    )

    is ListenedItem.Episode -> ResumeCard(id = id, title = item.title, subtitle = item.show, artworkUrl = item.artworkUrl)
}

/** [last] as [find] has it, while it is on air at [now]. */
private suspend fun stillOnAir(last: LastLive, now: Instant, find: suspend (id: String) -> Picked?): Picked? {
    // Past its scheduled end, a record that cannot be fetched is taken as gone, which reads as not on air.
    @Suppress("NullForError")
    val found = try {
        find(last.id)
    } catch (failure: IOException) {
        if (!last.isOverAt(now)) throw failure
        null
    }
    return found?.takeIf { it.isOnAirAt(now) }
}

private fun LastLive.card(): ResumeCard = ResumeCard(id = id, title = title, subtitle = subtitle, artworkUrl = artworkUrl, crests = crests)

private fun LastLive.isOverAt(now: Instant): Boolean = endsAt != null && endsAt <= now

private fun Picked.isOnAirAt(now: Instant): Boolean = facts.statusFacts.isLive && facts.statusFacts.window.endsAt.let { it == null || it > now }
