package app.sideline.radio.data

import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.appleLink
import app.sideline.radio.data.api.primaryBackgroundColor
import app.sideline.radio.data.api.streamUrl
import app.sideline.radio.rules.Playable
import kotlin.time.Instant

/** A podcast show as the lists show it. */
data class PodcastShow(
    val id: String,
    /** Null when the API sends none. */
    val title: String?,
    /** The school or network behind the show. */
    val school: String?,
    val artworkUrl: String?,
    // The redesign.
    /** As the API counts them: 211 for Longhorn Network on 2026-12-05. */
    val episodeCount: Int?,
    val appleLink: String?,
    val spotifyLink: String?,
    val color: ArgbColor? = null,
)

data class PodcastEpisode(
    val id: String,
    /** Null when the API sends none. */
    val title: String?,
    val publishedAt: Instant,
    /** Null when the API lists nothing playable. */
    val streamUrl: String?,
    val artworkUrl: String?,
    /** The show's id: an episode's title does not name its show. */
    val showId: String?,
    val color: ArgbColor? = null,
)

fun ContentItem.toPodcastShow() = PodcastShow(
    id = contentUid,
    title = title,
    school = sources.firstOrNull()?.name,
    artworkUrl = artworkUrl(),
    episodeCount = totalEpisodes,
    appleLink = appleLink,
    spotifyLink = spotifyPodcastLink?.takeIf { it.startsWith("http") },
    color = sources.firstOrNull()?.colors.primaryBackgroundColor(),
)

fun ContentItem.toPodcastEpisode() = PodcastEpisode(
    id = contentUid,
    title = title,
    publishedAt = publishDate,
    streamUrl = streamUrl(),
    artworkUrl = artworkUrl(),
    showId = parentContentUid,
    color = sources.firstOrNull()?.colors.primaryBackgroundColor(),
)

/**
 * Plays the URL from the JSON as it is: the redirects behind it hand out a short-lived token. Under its [show]'s title;
 * with no subtitle, and no show kept in the history, when the show is not known.
 */
fun PodcastEpisode.toPlayable(show: PodcastShow?): Playable? = streamUrl?.let { url ->
    val shownColor = color ?: show?.color
    Playable(
        id = id,
        streamUrl = url,
        title = title,
        subtitle = show?.title,
        artworkUrl = artworkUrl,
        isLive = false,
        description = ListenedItem.Episode(title, show?.title, artworkUrl, shownColor),
        color = shownColor,
    )
}

// One show sends {"url": ""} when it has no artwork.
private fun ContentItem.artworkUrl(): String? = image?.url?.takeIf { it.isNotBlank() }
