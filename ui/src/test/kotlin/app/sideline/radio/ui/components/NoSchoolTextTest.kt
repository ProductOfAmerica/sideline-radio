package app.sideline.radio.ui.components

import app.sideline.radio.core.NowPlaying
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.rowAt
import app.sideline.radio.playback.loaded
import app.sideline.radio.ui.player.PlayerDetails
import app.sideline.radio.ui.player.playerSubtitle
import app.sideline.radio.ui.player.playerTitle
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

private val JSON = Json { ignoreUnknownKeys = true }

/** What a row and the player write for a broadcast that names no school: what they wrote when its home name was empty. */
class NoSchoolTextTest {

    private val newYork = TimeZone.of("America/New_York")
    private val beforeTipOff = Instant.parse("2026-12-05T18:40:00Z")

    // Oklahoma's call of its game with Michigan, with neither a source nor the game's school.
    private val oklahoma = linkedItems()[3]
    private val noSchool = oklahoma.copy(sources = emptyList(), game = oklahoma.game?.copy(school = null))
    private val player = NowPlaying(loaded(oklahoma.contentUid, isLive = true))

    @Test
    fun `a game is written with nothing before its opponent`() {
        val row = noSchool.rowAt(beforeTipOff, newYork)

        assertEquals(" v Michigan", rowNames(row).text)
        assertEquals("Women's basketball · Oklahoma vs. Michigan", rowMeta(row))
        assertEquals(" v Michigan", playerTitle(player, PlayerDetails.Broadcast(row)))
        assertEquals("Women's basketball", playerSubtitle(player, PlayerDetails.Broadcast(row)))

        val scored = row.copy(home = row.home.copy(score = "70"), away = row.away?.copy(score = "64"))
        // Each score is kept with the word before it.
        assertEquals(" 70, Michigan 64", rowNames(scored).text.replace(oldChar = '\u00A0', newChar = ' '))
    }

    @Test
    fun `a show is written with its title, a blank second line, and nothing under the player's title`() {
        val row = noSchool.copy(title = "Sooner Sports Talk", game = null).rowAt(beforeTipOff, newYork)

        assertEquals("Sooner Sports Talk", rowNames(row).text)
        assertEquals("", rowMeta(row))
        assertEquals("Sooner Sports Talk", playerTitle(player, PlayerDetails.Broadcast(row)))
        // The player draws no line for it, as it drew none for the empty name (MetadataRow).
        assertNull(playerSubtitle(player, PlayerDetails.Broadcast(row)))
    }

    private fun linkedItems(): List<ContentItem> = JSON.decodeFromString(checkNotNull(javaClass.getResource("/content-live-linked.json")).readText())
}
