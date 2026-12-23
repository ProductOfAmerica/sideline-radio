package app.sideline.radio.ui.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import app.sideline.radio.core.Picked
import app.sideline.radio.data.api.ArgbColor
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.parseHexColor
import app.sideline.radio.data.facts
import app.sideline.radio.data.playableAt
import app.sideline.radio.data.rowAt
import app.sideline.radio.data.toPlayable
import app.sideline.radio.data.toPodcastEpisode
import app.sideline.radio.data.toPodcastShow
import app.sideline.radio.ui.theme.Sideline
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** Michigan's school id in content-live-linked.json. */
private const val MICHIGAN_SCHOOL_ID = 70

class MiniPlayerColorsTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `parseHexColor parses 6-digit, 3-digit and 8-digit hex strings and rejects invalid ones`() {
        assertEquals(ArgbColor(0xFF01274C.toInt()), parseHexColor("#01274c"))
        assertEquals(ArgbColor(0xFFB54D00.toInt()), parseHexColor(" #b54d00 "))
        assertEquals(ArgbColor(0xFFFFD200.toInt()), parseHexColor("FFD200"))
        assertEquals(ArgbColor(0xFFFF8800.toInt()), parseHexColor("#f80"))
        assertEquals(ArgbColor(0x80123456.toInt()), parseHexColor("#80123456"))
        assertNull(parseHexColor(null))
        assertNull(parseHexColor(""))
        assertNull(parseHexColor("#"))
        assertNull(parseHexColor("#12345"))
        assertNull(parseHexColor("not-a-color"))
    }

    @Test
    fun `a 3-digit colour is each digit twice, and one with a sign is unreadable`() {
        assertEquals(ArgbColor(0xFFAABBCC.toInt()), parseHexColor("#abc"))
        assertEquals(ArgbColor(0xFF001122.toInt()), parseHexColor("012"))
        // A sign is no hex digit, though Kotlin's number parsing takes one ahead of the digits.
        assertNull(parseHexColor("#+12"))
        assertNull(parseHexColor("#-12"))
    }

    @Test
    fun `the ground is kit js's solid of each team's color, one school's twice, and the inner grey with none`() {
        // kit.js's solid() of Michigan's and Louisville's colors, rounded as the browser rounds them.
        assertColor(expected = Color(red = 13, green = 58, blue = 102), actual = miniGround(ArgbColor(0xFF01274C.toInt())))
        assertColor(expected = Color(red = 112, green = 12, blue = 28), actual = miniGround(ArgbColor(0xFFC9001F.toInt())))
        // Black reads as the wash's neutral grey.
        assertColor(expected = Color(red = 87, green = 87, blue = 90), actual = miniGround(ArgbColor(0xFF000000.toInt())))

        val game = miniPlayerPalette(home = ArgbColor(0xFF01274C.toInt()), away = ArgbColor(0xFFC9001F.toInt()))
        assertEquals(miniGround(ArgbColor(0xFF01274C.toInt())), game.start)
        assertEquals(miniGround(ArgbColor(0xFFC9001F.toInt())), game.end)
        val school = miniPlayerPalette(home = ArgbColor(0xFFB54D00.toInt()), away = null)
        assertEquals(school.start, school.end)
        val none = miniPlayerPalette(home = null, away = null)
        assertEquals(Sideline.colors.inner, none.start)
        assertEquals(Sideline.colors.inner, none.end)
        assertEquals(Sideline.colors.ink, none.ink)
    }

    @Test
    fun `every text reads on every point of the bar, whatever two colors it runs between`() {
        // Every hue at a few strengths, the neutrals, the bright school colors, and no color at all.
        val channels = listOf(0x00, 0x88, 0xFF)
        val bright = listOf(0xFFCCFF00, 0xFFFFD200, 0xFFFFCB05, 0xFFFF8200, 0xFF3DA1ED).map { ArgbColor(it.toInt()) }
        val colors = channels.flatMap { red -> channels.flatMap { green -> channels.map { blue -> ArgbColor((0xFF shl 24) or (red shl 16) or (green shl 8) or blue) } } } + bright + null
        for ((home, away) in colors.flatMap { home -> colors.map { away -> home to away } }) {
            val faintest = faintest(miniPlayerPalette(home = home, away = away))
            assertTrue("$home to $away: $faintest", faintest >= 4.5f)
        }
    }

    @Test
    fun `white wherever it reads, the dark on a bright ground, and a bright end beside a dark one darkened`() {
        // The mockup's grounds keep their own color, white ink, the quiet ink at 78 percent and the light green.
        val michigan = miniPlayerPalette(home = ArgbColor(0xFF01274C.toInt()), away = null)
        assertEquals(miniGround(ArgbColor(0xFF01274C.toInt())), michigan.start)
        assertEquals(Sideline.colors.ink, michigan.ink)
        assertEquals(Sideline.colors.ink.copy(alpha = 0.78f), michigan.secondary)
        assertTrue(michigan.onAir != michigan.ink)

        val lime = ArgbColor(0xFFCCFF00.toInt())
        val alone = miniPlayerPalette(home = lime, away = null)
        assertEquals(miniGround(lime), alone.start)
        assertEquals(Sideline.colors.onButton, alone.ink)

        val navy = ArgbColor(0xFF01274C.toInt())
        val both = miniPlayerPalette(home = navy, away = lime)
        assertEquals(Sideline.colors.ink, both.ink)
        assertEquals(miniGround(navy), both.start)
        assertTrue(both.end.luminance() < miniGround(lime).luminance())
    }

    @Test
    fun `the playing game's teams come from its play intent, the away side's color from a crew of its school, else the school list's`() {
        val items = json.decodeFromString<List<ContentItem>>(fixture("content-live-linked.json"))
        val now = Instant.parse("2026-12-05T19:05:00Z")
        val oklahoma = items.first { it.contentUid == "oklahoma:allaccess-Live-2617" }
        val item = checkNotNull(oklahoma.rowAt(now).toPlayable())
        val pick = Picked(item, oklahoma.facts())

        val game = checkNotNull(pick.miniGame(schoolColors = emptyMap()))
        assertEquals(ArgbColor(0xFF880000.toInt()), game.homeColor)
        assertEquals(ArgbColor(0xFF01274C.toInt()), game.awayColor)
        // With no crew of Michigan's linked, the school list's color for its school id.
        val listed = ArgbColor(0xFF00274C.toInt())
        val alone = Picked(item, oklahoma.copy(alternates = emptyList()).facts())
        assertEquals(listed, alone.miniGame(schoolColors = mapOf(MICHIGAN_SCHOOL_ID to listed))?.awayColor)
        assertNull(alone.miniGame(schoolColors = emptyMap())?.awayColor)
        // Another item loaded since: nothing of the one picked before.
        val other = checkNotNull(items.first { it.contentUid == "rhodeisland:allaccess-Live-539" }.rowAt(now).toPlayable())
        assertFalse(pick.covers(other.id))
    }

    @Test
    fun `broadcast and crew playables carry their respective school colors`() {
        val items = json.decodeFromString<List<ContentItem>>(fixture("content-live-linked.json"))
        val now = Instant.parse("2026-12-05T19:05:00Z")
        val row = items.first { it.contentUid == "oklahoma:allaccess-Live-2617" }.rowAt(now)

        assertEquals(ArgbColor(0xFF880000.toInt()), row.toPlayable()?.color)
        val michiganCrew = row.crews.first { it.school?.name == "Michigan" }
        assertEquals(ArgbColor(0xFF01274C.toInt()), row.playableAt(michiganCrew, now)?.color)
    }

    @Test
    fun `podcast playables carry their school color`() {
        val showItem = json.decodeFromString<ContentItem>(fixture("content-item-podcast.json"))
        val episodes = json.decodeFromString<List<ContentItem>>(fixture("episodes-latest.json"))
        val show = showItem.toPodcastShow()
        val episode = episodes.first().toPodcastEpisode()

        assertEquals(ArgbColor(0xFFB54D00.toInt()), show.color)
        assertEquals(ArgbColor(0xFF01274C.toInt()), episode.color)
        assertEquals(ArgbColor(0xFF01274C.toInt()), episode.toPlayable(show)?.color)
    }

    /** The least contrast any of [palette]'s texts has anywhere along its ground. */
    private fun faintest(palette: MiniPlayerPalette): Float = (0..510).minOf { step ->
        val ground = palette.end.copy(alpha = step / 510f).compositeOver(palette.start)
        listOf(palette.ink, palette.secondary, palette.onAir).minOf { text -> contrastRatio(first = text.compositeOver(ground), second = ground) }
    }

    private fun assertColor(expected: Color, actual: Color) {
        // The browser rounds each channel to a whole number of 255.
        for ((want, got) in listOf(expected.red to actual.red, expected.green to actual.green, expected.blue to actual.blue)) assertEquals(want, got, 1f / 255f)
    }

    private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResourceAsStream(name)) { "missing fixture $name" }
        .bufferedReader()
        .use { it.readText() }
}
