package app.sideline.radio.playback

import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import app.sideline.radio.core.CatalogList
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.Picked
import app.sideline.radio.core.card
import app.sideline.radio.core.need
import app.sideline.radio.core.picked
import app.sideline.radio.core.restored
import app.sideline.radio.core.shownAs
import app.sideline.radio.core.todayListed
import app.sideline.radio.data.Listened
import app.sideline.radio.data.Matchup
import app.sideline.radio.data.PodcastShow
import app.sideline.radio.data.SCHOOL_ORDER
import app.sideline.radio.data.School
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.ContextFilter
import app.sideline.radio.data.api.item
import app.sideline.radio.data.api.liveAndUpcoming
import app.sideline.radio.data.api.podcastEpisodes
import app.sideline.radio.data.api.podcastShows
import app.sideline.radio.data.api.replays
import app.sideline.radio.data.facts
import app.sideline.radio.data.inProgress
import app.sideline.radio.data.playableAt
import app.sideline.radio.data.present
import app.sideline.radio.data.toPlayable
import app.sideline.radio.data.toPodcastEpisode
import app.sideline.radio.data.toPodcastShow
import app.sideline.radio.data.toSchool
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.Playable
import app.sideline.radio.rules.ShownAs
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.datetime.TimeZone
import java.io.IOException
import kotlin.time.Instant

private const val ROOT = "root"
private const val ON_AIR = "on-air"
private const val MY_TEAMS = "my-teams"
private const val TEAMS = "teams"
private const val PODCASTS = "podcasts"

// No contentUid starts with these, so a prefix tells a folder from a broadcast.
private const val TEAM = "team/"
private const val SHOW = "show/"

// The groups of My teams, once there is something to continue.
private const val ON_AIR_GROUP = "On air"
private const val CONTINUE_GROUP = "Continue listening"

/**
 * The browse tree a car shows: On air, My teams, Teams and Podcasts. On air and My teams are made from
 * today's list in the [core]'s catalog, which the phone's screens read too, and My teams lists after it what was left
 * unfinished, from the listening [history]. The rest is built from the same requests as the phone's screens, so the two
 * share the HTTP cache.
 *
 * A playable item's id is its contentUid, as on the phone. The time and the listener's zone are the [clock]'s.
 */
internal class Library(
    private val api: ContentApi,
    private val core: Core,
    private val history: Flow<List<Listened>>,
    val artwork: ArtworkAddresses,
    private val clock: Clock,
) {

    val root: MediaItem = carFolder(artwork, id = ROOT, title = "Sideline Radio")

    suspend fun children(parentId: String): List<MediaItem> {
        val now = clock.now()
        val zone = clock.zone()
        return when {
            parentId == ROOT -> listOf(
                carFolder(artwork, id = ON_AIR, title = "On air"),
                carFolder(artwork, id = MY_TEAMS, title = "My teams"),
                carFolder(artwork, id = TEAMS, title = "Teams"),
                carFolder(artwork, id = PODCASTS, title = "Podcasts"),
            )

            parentId == ON_AIR -> onAirItems(now, zone) { rows, mine -> rows.sortedByDescending { row -> row.sourceUids.any(mine::contains) } }

            parentId == MY_TEAMS -> myTeams(now, zone)

            parentId == TEAMS -> {
                val mine = shownAs().starred
                api.sources().asSequence().map { it.toSchool() }
                    .sortedWith(compareByDescending<School> { it.id in mine }.then(SCHOOL_ORDER))
                    .map { carFolder(artwork, id = TEAM + it.id, title = it.name, artworkUrl = it.logoUrl) }
                    .toList()
            }

            parentId.startsWith(TEAM) -> {
                val team = listOf(ContextFilter(sourceUids = listOf(parentId.removePrefix(TEAM))))
                val shownAs = shownAs()
                val live = onAir(carRows(api.liveAndUpcoming(now, zone, team), shownAs, now, zone), now)
                val replays = carRows(api.replays(now, team), shownAs, now, zone)
                (live + replays).mapNotNull(::rowEntry)
            }

            parentId == PODCASTS ->
                api.podcastShows(now, zone).map { it.toPodcastShow() }
                    .map { carShow(it, artwork) }

            parentId.startsWith(SHOW) -> episodes(parentId.removePrefix(SHOW), now, zone).map { carEntry(it, artwork) }

            else -> emptyList()
        }.withIds()
    }

    /**
     * What an id a controller asked to play plays, fetched by id, with the facts of its broadcast: its record's, or an
     * episode's own. When the record cannot be fetched, today's list in the [core]'s catalog stands in for it, as on the
     * phone (MainActivity.startBroadcast); with neither, the fetch's IOException. Null when the API has nothing playable for it.
     */
    suspend fun playable(contentUid: String): Picked? {
        val item = try {
            api.item(contentUid)
        } catch (failure: IOException) {
            // A request cancelled while its answer was read still lands here: it plays nothing.
            currentCoroutineContext().ensureActive()
            core.restored().todayListed(clock.now())?.firstOrNull { listed -> listed.contentUid == contentUid } ?: throw failure
        }
        val show = item.parentContentUid
        return if (show == null) {
            val now = clock.now()
            carRows(listOf(item), shownAs(), now, clock.zone()).single().playableAt(now)?.let { playable -> Picked(playable, item.facts()) }
        } else {
            // From its own record, as the phone resumes it: an episode left unfinished can be older than its show's newest page.
            item.toPodcastEpisode().toPlayable(api.item(show).toPodcastShow())?.picked()
        }
    }

    /** Today's broadcasts, on air or not, shown as [shownAs] has them. */
    suspend fun todayRows(shownAs: ShownAs, now: Instant = clock.now(), zone: TimeZone = clock.zone()): List<Matchup> = carRows(today(), shownAs, now, zone)

    /** The listener's stars, scores switch and board as the core holds them, once the stores are read. */
    suspend fun shownAs(): ShownAs = core.state.mapNotNull { state -> state.shownAs }.first()

    private fun rowEntry(row: Matchup): MediaItem? = row.toPlayable()?.let { carEntry(it, artwork) }

    /**
     * The listener's teams on air at [now], then the replays and episodes left unfinished, as Continue listening lists
     * them on the phone, the most recent first. With something to continue, that is shown even when today's list cannot be had.
     */
    private suspend fun myTeams(now: Instant, zone: TimeZone): List<MediaItem> {
        val unfinished = unfinished()
        val live = try {
            onAirItems(now, zone) { rows, mine -> rows.filter { row -> row.sourceUids.any(mine::contains) } }
        } catch (failure: IOException) {
            if (unfinished.isEmpty()) throw failure
            emptyList()
        }
        return if (unfinished.isEmpty()) live else live.map { it.inGroup(ON_AIR_GROUP) } + unfinished.map { it.inGroup(CONTINUE_GROUP) }
    }

    /** The rows of Continue listening, made from what is kept of each, or none when the history cannot be read. */
    private suspend fun unfinished(): List<MediaItem> = try {
        inProgress(history.first()).map { it.entry.card().toMediaItem(artwork, CoverLayout.Centered) }
    } catch (_: IOException) {
        emptyList()
    }

    /** Today's broadcasts on air at [now], as [arrange] orders or narrows them given the listener's stars, as playable items. */
    private suspend fun onAirItems(now: Instant, zone: TimeZone, arrange: (rows: List<Matchup>, starred: Set<String>) -> List<Matchup>): List<MediaItem> {
        val shownAs = shownAs()
        return arrange(onAir(todayRows(shownAs, now, zone), now), shownAs.starred).mapNotNull(::rowEntry)
    }

    /** Today's list as the catalog holds it once a need of it is met. With none, the failure, as an IOException like a failed request's. */
    private suspend fun today(): List<ContentItem> = when (val listed = core.need(CatalogList.Today).catalog.today.load) {
        is Load.Loaded -> listed.value

        is Load.Failed -> throw IOException(listed.reason)

        // Not after a need is met, with the media service attached: it asks, and the request ends one way or the other.
        Load.Loading -> throw IOException("Today's list was never asked for")
    }

    private suspend fun episodes(showUid: String, now: Instant, zone: TimeZone): List<Playable> {
        val show = api.item(showUid).toPodcastShow()
        return api.podcastEpisodes(showUid, now, zone).mapNotNull { it.toPodcastEpisode().toPlayable(show) }
    }
}

/**
 * The car's selector: [items]' rows as the phone's lists present them, with the stars, scores switch, board and hold
 * [shownAs], at [now], the moment the car asked. Nothing wakes the core for the car: it lists again when it asks again.
 */
internal fun carRows(items: List<ContentItem>, shownAs: ShownAs, now: Instant, zone: TimeZone): List<Matchup> = items.map { item -> present(item.facts(), now, zone, shownAs.board, shownAs.scores, shownAs.hold) }

/** A playable row. The stream URL is left out on purpose: the service adds it when the row is played. */
internal fun carEntry(playable: Playable, artwork: ArtworkAddresses): MediaItem = MediaItem.Builder()
    .setMediaId(playable.id)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(playable.title)
            .setArtist(playable.subtitle)
            .setArtworkUri(artworkOf(playable.artworkUrl, playable.crests, CoverLayout.Centered)?.let { ArtworkProvider.uriFor(it, artwork) })
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .build(),
    )
    .build()

/** A podcast show as a folder of its episodes. */
internal fun carShow(show: PodcastShow, artwork: ArtworkAddresses): MediaItem = carFolder(artwork, id = SHOW + show.id, title = show.title, subtitle = show.school, artworkUrl = show.artworkUrl)

/** This row under the heading [title] in a car's list, where rows of one heading stand together. */
@OptIn(UnstableApi::class)
internal fun MediaItem.inGroup(title: String): MediaItem = buildUpon()
    .setMediaMetadata(
        mediaMetadata.buildUpon()
            .setExtras(Bundle().apply { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, title) })
            .build(),
    )
    .build()

/** These rows without any whose id is empty, which the API could send: Media3 throws when a browser is answered with one. */
internal fun List<MediaItem>.withIds(): List<MediaItem> = filter { item -> item.mediaId.isNotEmpty() }

private fun carFolder(artwork: ArtworkAddresses, id: String, title: String?, subtitle: String? = null, artworkUrl: String? = null): MediaItem = MediaItem.Builder()
    .setMediaId(id)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(subtitle)
            .setArtworkUri(artworkUrl?.let { ArtworkProvider.uriFor(Artwork.Image(it), artwork) })
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .build(),
    )
    .build()

// What can be played now: a broadcast open for its pregame too.
private fun onAir(rows: List<Matchup>, now: Instant): List<Matchup> = rows.filter { it.playableAt(now) != null }
