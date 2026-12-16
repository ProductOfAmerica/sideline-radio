package app.sideline.radio.lists

import app.sideline.radio.data.PodcastEpisode
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.toPlayable
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.Playable

/** What Live shows under today's lists. */
sealed interface LatestEpisodes {
    /** Something is on air: nothing is added. */
    data object SomethingOnAir : LatestEpisodes

    /** Nothing in today's list is on air: the newest episodes of every show, as far as they have loaded, dated from [today]. */
    data class NothingOnAir(val episodes: Load<List<LatestEpisode>>, val today: ListenerDay) : LatestEpisodes
}

/** One of the newest episodes, with its show, which is null when the list of shows does not have it. */
data class LatestEpisode(val episode: PodcastEpisode, val show: PodcastShow?)

/** As the show page plays an episode ([PodcastEpisode.toPlayable]). */
fun LatestEpisode.toPlayable(): Playable? = episode.toPlayable(show)
