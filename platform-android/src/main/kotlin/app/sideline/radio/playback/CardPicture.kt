package app.sideline.radio.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Puts the pair of teams on the card of the item [player] has loaded in place of the single logo that stood in while
 * [covers] made it, in [scope].
 *
 * A card loads a picture once for each address, so the change gives the item another address signed by [artwork], with its
 * stream as it was, which the player takes without interrupting it. A listener on the raw player. Main thread only,
 * [scope]'s too.
 */
internal class CardPicture(private val player: Player, private val covers: Covers, private val artwork: ArtworkAddresses, private val scope: CoroutineScope) : Player.Listener {

    // The item and pair last asked for. A stream started again loads the same item, so a pair that cannot be had is not
    // asked for again with each reconnect.
    private var asked: Pair<String, Artwork.Cover>? = null

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val item = mediaItem ?: return
        val shown = coverOf(item) ?: return
        val wanting = item.mediaId to shown
        if (wanting == asked) return
        asked = wanting
        scope.launch { swapInPair(shown) }
    }

    /** Where the pair of [cover] is not made yet, makes it, then has the card load it in place of what stood in. */
    private suspend fun swapInPair(cover: Artwork.Cover) {
        if (covers.kept(cover) != null) return
        try {
            covers.cover(cover)
        } catch (_: IOException) {
            // The single logo stays on the card.
            return
        }
        player.currentMediaItem?.takeIf { coverOf(it) == cover }?.let { put(it, cover) }
    }

    private fun coverOf(item: MediaItem): Artwork.Cover? = item.mediaMetadata.artworkUri?.let { ArtworkProvider.artworkAt(it, artwork) } as? Artwork.Cover

    private fun put(item: MediaItem, cover: Artwork.Cover) {
        val metadata = item.mediaMetadata.buildUpon().setArtworkUri(ArtworkProvider.uriFor(cover, artwork, standIn = false)).build()
        player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(metadata).build())
    }
}
