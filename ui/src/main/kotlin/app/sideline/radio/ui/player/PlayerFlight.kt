package app.sideline.radio.ui.player

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.lerp

/** An end of the card's way, where its art is drawn at rest. */
internal enum class ArtEnd { Mini, Hero }

/** A piece of art at an end: a game's two teams, or the one piece of anything else. */
internal enum class ArtSlot { Home, Away, Single }

/** A piece of art at one end: its image, its [size], where it is once placed, and what recorded it. */
internal data class ArtPiece(val url: String?, val size: IntSize, val coordinates: LayoutCoordinates?, val owner: Any)

/** Where a flyer goes [from], in the mini player's row, and [to], in the page. */
internal data class FlightPath(val from: Rect, val to: Rect)

/**
 * The art's flight between the card's two ends. While the card is between them, each piece the ends share is drawn at
 * neither: a flyer draws it, on its way from the one to the other, so there is one copy of each at any time. Each end's
 * composables say where their pieces are with [place].
 */
@Stable
internal class PlayerFlight(private val motion: PlayerMotion) {
    /** The mini player's row, which its pieces' places are measured from. */
    var miniRoot by mutableStateOf<LayoutCoordinates?>(null)

    /** The page's column, which the hero's pieces' places are measured from: down the page's scroll, not its shift. */
    var pageRoot by mutableStateOf<LayoutCoordinates?>(null)

    private val pieces = ArtEnd.entries.associateWith { ArtSlot.entries.map { mutableStateOf<ArtPiece?>(null) } }
    private val flyers = ArtSlot.entries.map { mutableStateOf(false) }

    // Read by every piece and flyer each frame of a flight, so made anew only when a piece changes.
    private val pairs by derivedStateOf { artPairs(mini = images(ArtEnd.Mini), hero = images(ArtEnd.Hero)) }

    /** Records where the art of [url] at [end] in [slot] is, and draws nothing of it while a flyer carries it. */
    fun place(end: ArtEnd, slot: ArtSlot, url: String?): Modifier = ArtElement(this, end, slot, url)

    /** The piece at [end] in [slot], as it was last recorded. */
    fun piece(end: ArtEnd, slot: ArtSlot): MutableState<ArtPiece?> = pieces.getValue(end)[slot.ordinal]

    /** Whether a flyer draws the piece at [end] in [slot] now. */
    fun carries(end: ArtEnd, slot: ArtSlot): Boolean {
        if (!motion.flying) return false
        val hero = if (end == ArtEnd.Mini) pairs[slot] else slot.takeIf { it in pairs.values }
        return hero != null && flyers[hero.ordinal].value && path(hero) != null
    }

    /** A flyer for the hero's [slot] is composed, or gone. */
    fun ready(slot: ArtSlot, composed: Boolean) {
        flyers[slot.ordinal].value = composed
    }

    /** The mean height down the page of the hero's art that is paired with the mini player's; null while none is placed. */
    fun heroCentreY(): Float? {
        val centres = pairs.values.mapNotNull { slot -> bounds(pageRoot, piece(ArtEnd.Hero, slot).value)?.center?.y }
        return if (centres.isEmpty()) null else centres.average().toFloat()
    }

    /** The flyer's way for the hero's [slot]; null with no mini piece paired with it, or while either is not placed. */
    fun path(slot: ArtSlot): FlightPath? {
        val mini = pairs.entries.firstOrNull { it.value == slot }?.key ?: return null
        val from = bounds(miniRoot, piece(ArtEnd.Mini, mini).value) ?: return null
        val to = bounds(pageRoot, piece(ArtEnd.Hero, slot).value) ?: return null
        return FlightPath(from, to)
    }

    /** How large the flyer for the hero's [slot] is at [progress], against the hero's art; null while it has no way. */
    fun scale(slot: ArtSlot, progress: Float): Float? = path(slot)?.let { way -> lerp(way.from.width, way.to.width, progress) / way.to.width }

    private fun images(end: ArtEnd): Map<ArtSlot, String?> = ArtSlot.entries.mapNotNull { slot -> piece(end, slot).value?.let { piece -> slot to piece.url } }.toMap()
}

/**
 * Each mini piece's hero piece: the one with its image, else the one in its slot where no other has taken it. A piece
 * with no image, or no partner, stays where it is.
 */
internal fun artPairs(mini: Map<ArtSlot, String?>, hero: Map<ArtSlot, String?>): Map<ArtSlot, ArtSlot> {
    val byImage = mini.mapNotNull { (slot, url) -> hero.entries.firstOrNull { entry -> url != null && entry.value == url }?.let { match -> slot to match.key } }.toMap()
    val bySlot = mini.keys.filter { slot -> slot !in byImage && mini[slot] != null && hero[slot] != null && slot !in byImage.values }
    return byImage + bySlot.associateWith { it }
}

/** Where [piece] is within [root], clipped by neither; null while either is not placed, or it has no size. */
private fun bounds(root: LayoutCoordinates?, piece: ArtPiece?): Rect? {
    val placed = piece?.coordinates?.takeIf { it.isAttached } ?: return null
    val base = root?.takeIf { it.isAttached } ?: return null
    return base.localBoundingBoxOf(placed, clipBounds = false).takeIf { !it.isEmpty }
}

/** [PlayerFlight.place]. */
private data class ArtElement(val flight: PlayerFlight, val end: ArtEnd, val slot: ArtSlot, val url: String?) : ModifierNodeElement<ArtNode>() {
    override fun create(): ArtNode = ArtNode(this)

    override fun update(node: ArtNode) = node.moveTo(this)

    override fun InspectorInfo.inspectableProperties() {
        name = "art"
        properties["slot"] = slot
    }
}

private class ArtNode(private var art: ArtElement) :
    Modifier.Node(),
    LayoutAwareModifierNode,
    DrawModifierNode {
    private var size = IntSize.Zero
    private var coordinates: LayoutCoordinates? = null

    override fun onRemeasured(size: IntSize) {
        this.size = size
        record()
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        record()
    }

    override fun onDetach() {
        forget()
        coordinates = null
    }

    // Read as it draws, after layout: the flyer reads the same places in the same pass, so no frame has neither.
    override fun ContentDrawScope.draw() {
        if (!art.flight.carries(art.end, art.slot)) drawContent()
    }

    fun moveTo(next: ArtElement) {
        forget()
        art = next
        record()
    }

    private fun record() {
        art.flight.piece(art.end, art.slot).value = ArtPiece(art.url, size, coordinates, owner = this)
    }

    private fun forget() {
        val recorded = art.flight.piece(art.end, art.slot)
        // A node that took this slot since keeps its own record.
        if (recorded.value?.owner === this) recorded.value = null
    }
}
