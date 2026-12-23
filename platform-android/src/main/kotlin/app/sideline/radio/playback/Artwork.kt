package app.sideline.radio.playback

import android.os.Build
import app.sideline.radio.data.Crests
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** The layout this phone's media card calls for. */
internal val PHONE_LAYOUT: CoverLayout = layoutOn(Build.MANUFACTURER)

// An address is either a web address, which starts "http", or this and a Cover's JSON.
private const val COVER = "cover:"

private val COVER_JSON = Json { ignoreUnknownKeys = true }

/** Where a cover's teams stand in its square. */
@Serializable
enum class CoverLayout {
    /** Large and in the middle: a car's lists, and the media card of any phone but a Samsung. */
    Centered,

    /**
     * Small and at the right, for Samsung's media card. It shows the middle band of the square, darkened, with its title
     * at the left, an output button at the top right and the controls at the bottom.
     */
    Card,

    /** As large as the square holds them: a notification's large icon, as a reminder has. */
    Icon,
}

/** The [CoverLayout] of a phone's media card, by its [manufacturer]. */
internal fun layoutOn(manufacturer: String?): CoverLayout = if ("samsung".equals(manufacturer, ignoreCase = true)) CoverLayout.Card else CoverLayout.Centered

/**
 * The layout of the loaded item's picture: a car's screen's while Android Auto shows the phone ([inCar]), which has none of
 * the controls a Samsung's card lays over it, else the [phone]'s card's.
 */
internal fun cardLayout(inCar: Boolean, phone: CoverLayout = PHONE_LAYOUT): CoverLayout = if (inCar) CoverLayout.Centered else phone

/** What an artwork address of this app stands for. */
sealed interface Artwork {
    /** The image at [url], as it is. */
    data class Image(val url: String) : Artwork

    /**
     * A picture made of [crests], laid out as [layout]. [address] is the single image a screen of the app shows for the
     * same item, which stands in here while the picture cannot be made.
     */
    @Serializable
    data class Cover(val layout: CoverLayout, val crests: Crests, val address: String?) : Artwork
}

/** [this] as the text an address carries. */
internal fun Artwork.encoded(): String = when (this) {
    is Artwork.Image -> url
    is Artwork.Cover -> COVER + COVER_JSON.encodeToString(Artwork.Cover.serializer(), this)
}

/** [encoded] read back, or null for a cover this build cannot read. */
internal fun decodedArtwork(text: String): Artwork? {
    if (!text.startsWith(COVER)) return Artwork.Image(text)
    // Null for one a newer build made, as an older build installed over it may be asked for.
    @Suppress("NullForError")
    return try {
        COVER_JSON.decodeFromString(Artwork.Cover.serializer(), text.removePrefix(COVER))
    } catch (_: SerializationException) {
        null
    }
}

/** The picture of an item shown with [address] in the app and [crests] outside it, laid out as [layout]; null with neither. */
internal fun artworkOf(address: String?, crests: Crests?, layout: CoverLayout): Artwork? = if (crests != null) {
    Artwork.Cover(layout, crests, address)
} else {
    address?.let(Artwork::Image)
}
