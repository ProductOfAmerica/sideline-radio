package app.sideline.radio.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.loadedFacts
import app.sideline.radio.rules.Playable

/**
 * What the player loads of [this]: its id, address and display text. Its facts stay with its play intent, in the core's
 * listening state, where the service reads them by the item's id ([loadedFacts]).
 */
fun Playable.toMediaItem(artwork: ArtworkAddresses): MediaItem = MediaItem.Builder()
    .setMediaId(id)
    .setUri(streamUrl)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(subtitle)
            // Through the provider, because a car shows only artwork it can open as content.
            // With a stand-in: this item is one to be loaded, and the service swaps the pair in ([CardPicture]).
            .setArtworkUri(artworkOf(artworkUrl, crests, CoverLayout.Card)?.let { ArtworkProvider.uriFor(it, artwork, standIn = true) })
            .build(),
    )
    .build()

/**
 * What [toMediaItem] put in this item, as a [Playable]: its id, address and display text, with the artwork's own address
 * and crests in place of the provider's. None of its facts: it reads as an on-demand item with no description, and the
 * core gives it those its listening state holds ([loadedFacts]). Null for an item with no stream address, which the
 * player cannot load.
 */
fun MediaItem.toPlayable(artwork: ArtworkAddresses): Playable? {
    val streamUrl = localConfiguration?.uri?.toString() ?: return null
    val kept = mediaMetadata.artworkUri?.let { uri -> ArtworkProvider.artworkAt(uri, artwork) }
    return Playable(
        id = mediaId,
        streamUrl = streamUrl,
        title = mediaMetadata.title?.toString(),
        subtitle = mediaMetadata.artist?.toString(),
        artworkUrl = when (kept) {
            null -> null
            is Artwork.Image -> kept.url
            is Artwork.Cover -> kept.address
        },
        isLive = false,
        description = null,
        crests = (kept as? Artwork.Cover)?.crests,
    )
}

/**
 * Whether [item] is a broadcast heard as it happens, by the facts the core's listening state holds of it
 * ([loadedFacts]), never the catalog's. Not for an item no play intent put there.
 */
internal fun CoreState.isLive(item: MediaItem): Boolean = loadedFacts(item.mediaId)?.isLive == true

/**
 * Whether this item, a broadcast heard as it happens when [isLive], is a radio stream: a live stream with nothing to
 * rewind to, one endless response, as Icecast sends it. HLS, the other kind of live stream here, has a playlist and a
 * window.
 */
@OptIn(UnstableApi::class)
internal fun MediaItem.isRadioStream(isLive: Boolean): Boolean = isLive && localConfiguration?.uri?.let(Util::inferContentType) == C.CONTENT_TYPE_OTHER
