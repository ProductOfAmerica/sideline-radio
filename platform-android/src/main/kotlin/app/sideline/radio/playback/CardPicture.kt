package app.sideline.radio.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Keeps the picture of the item [player] has loaded the one to be shown now: laid out for where it is shown
 * ([cardLayout]), and the pair of teams in place of the single logo that stood in while [covers] made it, in [scope].
 *
 * A card loads a picture once for each address, so each change gives the item another address signed by [artwork], with
 * its stream as it was, which the player takes without interrupting it. A listener on the raw player. Main thread only,
 * [scope]'s too.
 */
internal class CardPicture(private val player: Player, private val covers: Covers, private val artwork: ArtworkAddresses, private val scope: CoroutineScope) : Player.Listener {

    private var inCar = false

    // The item and pair last asked for. A stream started again loads the same item, so a pair that cannot be had is not
    // asked for again with each reconnect.
    private var asked: Pair<String, Artwork.Cover>? = null

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = show()

    /** Android Auto began or ended showing the phone. */
    fun carChanged(connected: Boolean) {
        inCar = connected
        show()
    }

    private fun show() {
        val item = player.currentMediaItem ?: return
        val shown = coverOf(item) ?: return
        val wanted = shown.copy(layout = cardLayout(inCar))
        if (wanted != shown) put(item, wanted, standIn = true)
        val wanting = item.mediaId to wanted
        if (wanting == asked) return
        asked = wanting
        scope.launch { swapInPair(wanted) }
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
        player.currentMediaItem?.takeIf { coverOf(it) == cover }?.let { put(it, cover, standIn = false) }
    }

    private fun coverOf(item: MediaItem): Artwork.Cover? = item.mediaMetadata.artworkUri?.let { ArtworkProvider.artworkAt(it, artwork) } as? Artwork.Cover

    private fun put(item: MediaItem, cover: Artwork.Cover, standIn: Boolean) {
        val metadata = item.mediaMetadata.buildUpon().setArtworkUri(ArtworkProvider.uriFor(cover, artwork, standIn)).build()
        player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(metadata).build())
    }
}
