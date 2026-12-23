package app.sideline.radio.playback

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.sideline.radio.data.CachedFiles
import app.sideline.radio.data.Crest
import app.sideline.radio.data.Crests
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.ContentApi
import app.sideline.radio.data.api.Source
import app.sideline.radio.data.schoolColors
import app.sideline.radio.data.schoolTone
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest

/** A logo decoded no larger than this either way is still sharp on a disc of a cover. */
private const val LOGO_PIXELS = 512

// Raised when how a cover is drawn changes, so that the ones kept on a device are made anew.
private const val DRAWING = 1

// The answers that say a server does not have an image. Any other failure, a rate limit or a timeout among them, may pass.
private val NO_IMAGE_CODES = setOf(403, 404, 410)

/**
 * The images this app shows outside its screens, as files in [files]: an image of the web as it is, and the picture of a
 * broadcast's teams, made on this device. Each is fetched with [client] or made on the first request and kept, and made
 * again once it is old (see [CachedFiles]) while [remakes] says so.
 *
 * [api]'s school list colors a team that came without a color.
 */
class Covers(
    private val files: CachedFiles,
    private val client: OkHttpClient,
    private val api: ContentApi,
    private val remakes: () -> Boolean,
) {

    /**
     * The file of [artwork]. A cover that cannot be made now, its logos out of reach, gives its single image in its place.
     * IOException when there is nothing to give.
     */
    suspend fun file(artwork: Artwork): File = when (artwork) {
        is Artwork.Image -> image(artwork.url)

        is Artwork.Cover -> try {
            cover(artwork)
        } catch (failure: IOException) {
            image(artwork.address ?: throw failure)
        }
    }

    /** The picture of [cover]'s teams. IOException while a logo it has cannot be fetched. */
    suspend fun cover(cover: Artwork.Cover): File {
        val colors = colorsOf(listOfNotNull(cover.crests.home, cover.crests.away))
        val home = colors.first()
        val away = cover.crests.away?.let { colors.last() }
        // As the app's wash: with one side's color not known, both take the other's.
        val tones = schoolTone(home ?: away) to schoolTone(away ?: home)
        val draw: suspend () -> (OutputStream) -> Unit = {
            val homeTeam = DrawnTeam(tones.first, logo(cover.crests.home.logoUrl))
            val awayTeam = cover.crests.away?.let { DrawnTeam(tones.second, logo(it.logoUrl)) }
            val made = drawCover(cover.layout, home = homeTeam, away = awayTeam)
            val write: (OutputStream) -> Unit = { out -> made.compress(Bitmap.CompressFormat.PNG, 100, out) }
            write
        }
        // The tones are in the name, so that a color learned later makes another picture.
        return kept(nameOf("$DRAWING|${cover.encoded()}|${tones.first.argb}|${tones.second.argb}"), draw)
    }

    /** The picture of [crests] as a notification's icon, a bitmap at least [pixels] a side; null while it cannot be made. */
    suspend fun bitmap(crests: Crests, pixels: Int): Bitmap? {
        // Null when a logo cannot be fetched: who asked goes without a picture.
        @Suppress("NullForError")
        val file = try {
            cover(Artwork.Cover(CoverLayout.Icon, crests, address = null))
        } catch (_: IOException) {
            null
        }
        return file?.let { decoded(it, pixels) }
    }

    private suspend fun image(url: String): File {
        val download: suspend () -> (OutputStream) -> Unit = { { out -> download(url, out) } }
        return kept(nameOf(url), download)
    }

    // A file not on the device is made for whoever asked for it; an old one is made again only while a screen is
    // attached, never for a car alone.
    private suspend fun kept(name: String, make: suspend () -> (OutputStream) -> Unit): File = files.get(name, make = make, remake = make.takeIf { remakes() })

    /** The logo at [url] decoded, or null when there is none: no address, no file at its source, or no image in it. */
    @Suppress("NullForError")
    private suspend fun logo(url: String?): Bitmap? {
        if (url == null) return null
        val file = try {
            image(url)
        } catch (_: NoImageThere) {
            return null
        }
        return decoded(file, LOGO_PIXELS)
    }

    /** The image in [file], sampled down towards [pixels] a side, or null when it holds none. */
    private fun decoded(file: File, pixels: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val options = BitmapFactory.Options().apply { inSampleSize = sampleFor(pixels = maxOf(bounds.outWidth, bounds.outHeight), wanted = pixels) }
        return BitmapFactory.decodeFile(file.path, options)
    }

    /** Each crest's color: its own, else its school's in the school list, which is read only when one has none of its own. */
    private suspend fun colorsOf(crests: List<Crest>): List<ArgbColor?> {
        val missing = crests.any { it.color == null && it.schoolId != null }
        return crestColors(crests, if (missing) schools()?.let(::schoolColors).orEmpty() else emptyMap())
    }

    /** The school list as this process has it, else asked for, or null when it cannot be had: a team then reads as colorless. */
    @Suppress("NullForError")
    private suspend fun schools(): List<Source>? = try {
        api.schoolList.first() ?: api.sources()
    } catch (_: IOException) {
        null
    }

    /** Downloads [url] straight into [out]. */
    private fun download(url: String, out: OutputStream) {
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (meansNoImage(response.code)) throw NoImageThere("$url answered ${response.code}")
            if (!response.isSuccessful) throw IOException("$url answered ${response.code}")
            response.body.byteStream().copyTo(out)
        }
    }

    private fun nameOf(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}

/** Whether a server answering [code] has no image to give, as opposed to one it could not send this time. */
internal fun meansNoImage(code: Int): Boolean = code in NO_IMAGE_CODES

/** Each of [crests]' colors: its own, else the one [bySchool] has for its school. */
internal fun crestColors(crests: List<Crest>, bySchool: Map<Int, ArgbColor>): List<ArgbColor?> = crests.map { it.color ?: it.schoolId?.let(bySchool::get) }

/** The largest power of two an image [pixels] long can be divided by and stay at least [wanted] long, as BitmapFactory samples. */
internal fun sampleFor(pixels: Int, wanted: Int): Int = generateSequence(1) { it * 2 }.first { pixels / (it * 2) < wanted }

/** Where [Covers] finds nothing to draw: an image its server says it does not have, as opposed to one it could not send. */
private class NoImageThere(message: String) : IOException(message)
