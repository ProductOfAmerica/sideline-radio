package app.sideline.radio.cards

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import app.sideline.radio.data.CachedFiles
import app.sideline.radio.playback.artworkName
import app.sideline.radio.playback.downloadArtwork
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** A disc of the pair, its overlap, and a logo in its disc: kit.css's .pair and .lg img. */
private const val DISC_SHARE = 0.58f
private const val OVERLAP_SHARE = 0.28f
private const val LOGO_SHARE = 0.7f

// Drawn within the middle of the icon: One UI puts a promoted notification's icon against the card's rounded corner,
// which cut the outer disc (Galaxy A16, One UI 8.5).
private const val DRAWN_SHARE = 0.9f

/** The ring of the field between the two discs: kit.css's 2 px box-shadow, rgba(18, 18, 18, .82). */
private const val RING_COLOR = 0xD1121212.toInt()
private const val RING_DP = 2

/**
 * A followed game's two logos as its notification's large icon: the pair the app's rows draw, the away team's over the
 * home team's. Each logo is fetched once into [files], which the car's artwork shares, and kept for the process.
 */
class ScoreLogos(private val context: Context, private val files: CachedFiles, private val client: OkHttpClient) {
    private val logos = ConcurrentHashMap<String, Bitmap>()

    // Drawn once for each pair of logos, as a notification is posted at each change of its score.
    private val pairs = ConcurrentHashMap<List<Bitmap>, Bitmap>()

    private val side: Int by lazy { context.resources.getDimensionPixelSize(android.R.dimen.notification_large_icon_width) }

    /** The pair, or the one disc, of those of [home] and [away]'s logos on hand; null with neither. */
    fun cached(home: String?, away: String?): Bitmap? {
        val held = listOfNotNull(home, away).mapNotNull(logos::get)
        return if (held.isEmpty()) null else pairs.computeIfAbsent(held, ::draw)
    }

    /** Whether a logo [home] or [away] names is not on hand. */
    fun lacks(home: String?, away: String?): Boolean = listOfNotNull(home, away).any { url -> !logos.containsKey(url) }

    /** Fetches the logos of [home] and [away] not on hand: true when any came. One that cannot be had is left out. */
    suspend fun load(home: String?, away: String?): Boolean = listOfNotNull(home, away).filterNot(logos::containsKey).count { url ->
        val logo = fetch(url)
        logo != null && logos.putIfAbsent(url, logo) == null
    } > 0

    // Null for a logo that cannot be had: an address that is no web address, no connection, or a file that is no image.
    @Suppress("NullForError")
    private suspend fun fetch(url: String): Bitmap? {
        if (url.toHttpUrlOrNull() == null) return null
        return try {
            decode(files.get(artworkName(url), make = { { out -> downloadArtwork(client, url, out) } }, remake = null))
        } catch (_: IOException) {
            null
        }
    }

    // Decoded near the icon's size: a school's logo can be far larger than it.
    private fun decode(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val longer = bounds.outWidth.coerceAtLeast(bounds.outHeight)
        val options = BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit(longer / side).coerceAtLeast(1) }
        return BitmapFactory.decodeFile(file.path, options)
    }

    private fun draw(held: List<Bitmap>): Bitmap {
        val icon = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(icon)
        val middle = side / 2f
        canvas.scale(DRAWN_SHARE, DRAWN_SHARE, middle, middle)
        val single = held.singleOrNull()
        if (single != null) {
            drawDisc(canvas, single, centerX = middle, radius = middle)
            return icon
        }
        val radius = side * DISC_SHARE / 2
        val step = radius * 2 * (1 - OVERLAP_SHARE)
        val first = middle - step / 2
        drawDisc(canvas, held[0], first, radius)
        canvas.drawCircle(first + step, middle, radius + RING_DP * context.resources.displayMetrics.density, fill(RING_COLOR))
        drawDisc(canvas, held[1], first + step, radius)
        return icon
    }

    /** A white disc, the ground a dark mark needs, with [logo] fitted in it. */
    private fun drawDisc(canvas: Canvas, logo: Bitmap, centerX: Float, radius: Float) {
        val centerY = side / 2f
        canvas.drawCircle(centerX, centerY, radius, fill(Color.WHITE))
        val box = radius * 2 * LOGO_SHARE
        val scale = (box / logo.width).coerceAtMost(box / logo.height)
        val halfWidth = logo.width * scale / 2
        val halfHeight = logo.height * scale / 2
        canvas.drawBitmap(logo, null, RectF(centerX - halfWidth, centerY - halfHeight, centerX + halfWidth, centerY + halfHeight), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
}
