package app.sideline.radio.playback

import androidx.media3.common.MediaItem
import app.sideline.radio.core.Clock
import app.sideline.radio.data.BroadcastStatus
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.ContextFilter
import app.sideline.radio.data.api.podcastEpisodes
import app.sideline.radio.data.api.podcastShows
import app.sideline.radio.data.api.replays
import app.sideline.radio.data.api.searchBroadcasts
import app.sideline.radio.data.api.searchEpisodes
import app.sideline.radio.data.playableAt
import app.sideline.radio.data.sameSchool
import app.sideline.radio.data.toPlayable
import app.sideline.radio.data.toPodcastEpisode
import app.sideline.radio.data.toPodcastShow
import app.sideline.radio.lists.SpokenBy
import app.sideline.radio.lists.schoolsInGames
import app.sideline.radio.lists.schoolsSpoken
import app.sideline.radio.lists.searchTerm
import app.sideline.radio.lists.showsSpoken
import app.sideline.radio.lists.titleRows
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.ShownAs
import kotlinx.coroutines.flow.first
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

private const val ON_AIR_GROUP = "On air"
private const val REPLAYS_GROUP = "Replays"
private const val PODCASTS_GROUP = "Podcasts"

/**
 * What the words of a voice request find for a car or an assistant, by Search's matching: the broadcasts on air and the
 * replays of the school they name, then shows by their titles, then what the service finds by title. The schools' and
 * shows' names are matched here; [library] gives today's list and the rows' presentation.
 */
internal class VoiceSearch(private val api: ContentApi, private val library: Library, private val clock: Clock) {

    /**
     * The id of the one item to play for [query], not blank: the newest episode of a show titled exactly that, unless a
     * school is called exactly that; else the named school's broadcast on air, else its newest replay; else the newest
     * episode of a show whose title holds it; else a broadcast or an episode the service finds by title. Words that only
     * start with a school's name ([SpokenBy.Start]) play a show or an episode titled with them ahead of its replay. Null
     * when nothing is found. IOException when a list it needs cannot be had.
     */
    suspend fun best(query: String): String? {
        val words = query.trim()
        val shownAs = library.shownAs()
        val searched = searched(words)
        val school = ofSchool(words, shownAs, searched)
        val titledSo = if (school.by == SpokenBy.Name) null else newestEpisode(showsNamed(words).firstOrNull { it.title.equals(words, ignoreCase = true) })
        return titledSo?.id
            ?: playedFor(school, words)?.id
            ?: newestEpisode(showsNamed(words).firstOrNull())?.id
            ?: titled(searched, shownAs).first()?.id
            ?: episodes(words).firstOrNull()?.id
    }

    /** Everything found for [query], as a car's search list shows it. As [best], it may fail. */
    suspend fun results(query: String): List<MediaItem> {
        val words = query.trim()
        val shownAs = library.shownAs()
        val searched = searched(words)
        val school = ofSchool(words, shownAs, searched)
        val title = titled(searched, shownAs)
        val shows = showsNamed(words)
        val rows = (school.onAir + title.onAir).map { it to ON_AIR_GROUP } + (school.replays + title.replays).map { it to REPLAYS_GROUP }
        val broadcasts = rows.mapNotNull { (playable, group) -> carEntry(playable, library.artwork).inGroup(group) to playable.id }
        val folders = shows.map { carShow(it, library.artwork).inGroup(PODCASTS_GROUP) to it.id }
        val episodes = episodes(words).map { carEntry(it, library.artwork).inGroup(PODCASTS_GROUP) to it.id }
        return (broadcasts + folders + episodes).distinctBy { (_, id) -> id }.map { (item, _) -> item }.withIds()
    }

    /** The broadcasts on air and the replays of the school [words] name, which [searched] may call by another name. */
    private suspend fun ofSchool(words: String, shownAs: ShownAs, searched: List<ContentItem>): Found {
        val sources = api.schoolList.first() ?: api.sources()
        val today = library.todayRows(shownAs)
        val calledSo = schoolsInGames(today + carRows(searched, shownAs, clock.now(), clock.zone()), words)
        val spoken = schoolsSpoken(sources, words, shownAs.starred, calledSo) ?: return Found.Nothing
        val sameSchool = sameSchool(sources)
        val ids = spoken.schools.flatMapTo(HashSet()) { sameSchool.of(it.id) }
        val onAir = onAirOf(today, ids, shownAs.starred, clock.now(), clock.zone())
        // The first school's alone: one request however many schools a few letters matched.
        val replays = api.replays(clock.now(), sameSchool.of(spoken.schools.first().id).map { ContextFilter(sourceUids = listOf(it)) })
        return Found(onAir, playable(rows(replays, shownAs), clock.now()), spoken.by)
    }

    /** What [best] plays of what was found of a [school], or null to look further. */
    private suspend fun playedFor(school: Found, words: String): Playable? = when (school.by) {
        SpokenBy.Start -> school.onAir.firstOrNull()
            ?: newestEpisode(showsNamed(words).firstOrNull())
            ?: episodes(words).firstOrNull { it.title?.contains(words, ignoreCase = true) == true }
            ?: school.replays.firstOrNull()

        SpokenBy.Name, SpokenBy.Part, null -> school.first()
    }

    /** The broadcasts the service finds by title or school name. None for too few letters to ask it, as in Search. */
    private suspend fun searched(words: String): List<ContentItem> = searchTerm(words)?.let { api.searchBroadcasts(it, clock.now(), clock.zone()) }.orEmpty()

    private fun titled(searched: List<ContentItem>, shownAs: ShownAs): Found {
        val (replays, onAir) = playable(rows(searched, shownAs), clock.now()).partition { !it.isLive }
        return Found(onAir, replays)
    }

    private suspend fun showsNamed(words: String): List<PodcastShow> = showsSpoken(api.podcastShows(clock.now(), clock.zone()).map { it.toPodcastShow() }, words)

    private suspend fun newestEpisode(show: PodcastShow?): Playable? {
        if (show == null) return null
        return api.podcastEpisodes(show.id, clock.now(), clock.zone()).firstNotNullOfOrNull { it.toPodcastEpisode().toPlayable(show) }
    }

    /** The episodes the service finds, those with [words] in their own titles first. */
    private suspend fun episodes(words: String): List<Playable> {
        val term = searchTerm(words) ?: return emptyList()
        return api.searchEpisodes(term, clock.now(), clock.zone())
            .mapNotNull { it.toPodcastEpisode().toPlayable(show = null) }
            .sortedByDescending { it.title?.contains(words, ignoreCase = true) == true }
    }

    private fun rows(items: List<ContentItem>, shownAs: ShownAs): List<Matchup> = titleRows(carRows(items, shownAs, clock.now(), clock.zone()), shownAs.starred, clock.zone())

    /** What was found of a school or by title; [by] is how a school was named, null for none. */
    private data class Found(val onAir: List<Playable>, val replays: List<Playable>, val by: SpokenBy? = null) {
        fun first(): Playable? = onAir.firstOrNull() ?: replays.firstOrNull()

        companion object {
            val Nothing = Found(emptyList(), emptyList())
        }
    }
}

/**
 * What plays of [today]'s broadcasts from a source in [ids] at [now], one for each linked game as the lists have them, so
 * that a countdown show does not stand for its game: the [starred] teams' first, each part live ahead of pregame, and
 * finished games last.
 */
internal fun onAirOf(today: List<Matchup>, ids: Set<String>, starred: Set<String>, now: Instant, zone: TimeZone): List<Playable> {
    // Narrowed before the games are merged, so that the named school's own call stands for its game.
    val named = today.filter { row -> row.playableAt(now) != null && row.sourceUids.any(ids::contains) }
    return playable(titleRows(named, starred, zone).sortedBy { row -> row.sourceUids.none(starred::contains) }, now)
}

// Those on air ahead of those whose game is over, whose station may have gone off.
private fun playable(rows: List<Matchup>, now: Instant): List<Playable> = rows.sortedBy { it.status is BroadcastStatus.Final }.mapNotNull { row -> row.playableAt(now) }
