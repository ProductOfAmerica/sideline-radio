package app.sideline.radio.lists

import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.PodcastEpisode
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.toPlayable
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.Playable
import kotlinx.datetime.LocalDate

/** What Live shows under today's lists. */
sealed interface LatestEpisodes {
    /** Something is on air: nothing is added. */
    data object SomethingOnAir : LatestEpisodes

    /** Nothing in today's list is on air: the newest episodes of every show, as far as they have loaded, dated from [today]. */
    data class NothingOnAir(val episodes: Load<List<LatestEpisode>>, val today: LocalDate) : LatestEpisodes
}

/** One of the newest episodes, with its show, which is null when the list of shows does not have it. */
data class LatestEpisode(val episode: PodcastEpisode, val show: PodcastShow?)

/** As the show page plays an episode, under its show's title; with no subtitle, and no show kept in the history, when the show is not known. */
fun LatestEpisode.toPlayable(): Playable? {
    val show = show ?: return episode.streamUrl?.let { url ->
        Playable(
            id = episode.id,
            streamUrl = url,
            title = episode.title,
            subtitle = null,
            artworkUrl = episode.artworkUrl,
            isLive = false,
            description = ListenedItem.Episode(episode.title, show = null, episode.artworkUrl),
            color = episode.color,
        )
    }
    return episode.toPlayable(show)
}
