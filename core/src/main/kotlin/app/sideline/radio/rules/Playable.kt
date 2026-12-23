package app.sideline.radio.rules

import app.sideline.radio.data.Crests
import app.sideline.radio.data.ListenedItem
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.scores.FeedKey
import kotlin.time.Instant

/**
 * Something the player can be asked to play. Its media item carries only its id, address and display text; the rest are
 * the facts its play intent hands to the core, where the playback service reads them ([app.sideline.radio.core.loadedFacts]).
 */
data class Playable(
    /** The API's contentUid. */
    val id: String,
    val streamUrl: String,
    /** Null when the API sends none. */
    val title: String?,
    val subtitle: String?,
    val artworkUrl: String?,
    /** A broadcast happening now, as opposed to a replay or a podcast episode. */
    val isLive: Boolean,
    /**
     * What the listening history keeps of it, for Continue listening to draw: null for a live
     * broadcast, of which nothing is kept. Its play intent hands it to the core, so the service
     * records it without a request. An on-demand item with none is not recorded.
     */
    val description: ListenedItem?,
    /** Scheduled end of a live broadcast. */
    val endsAt: Instant? = null,
    /**
     * Its game's start, for a live broadcast picked before then, as its row showed it. Not carried to the player: a tap's
     * play intent hands it to the core among its facts ([app.sideline.radio.core.picked]), which give what plays its
     * phase when the catalog does not hold it ([app.sideline.radio.core.nowPlaying]).
     */
    val startsAt: Instant? = null,
    /** A live broadcast picked once its game was over, as its row showed it. Not carried to the player, as [startsAt]. */
    val gameOver: Boolean = false,
    /** The tuned school or network's primary background color, when known. */
    val color: ArgbColor? = null,
    /** A live broadcast's game in ESPN's feed, its row's key, for the playback service's scores. */
    val feedKey: FeedKey? = null,
    /** The teams its picture shows outside the app; null for what keeps its own, [artworkUrl], as an episode does. */
    val crests: Crests? = null,
)
