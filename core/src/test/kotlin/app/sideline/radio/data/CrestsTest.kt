package app.sideline.radio.data

import app.sideline.radio.data.api.ArgbColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The teams a kept replay's picture is made of. */
class CrestsTest {

    private val navy = ArgbColor(0xFF00274C.toInt())
    private val red = ArgbColor(0xFFAD0000.toInt())

    @Test
    fun `a kept replay gives both teams with their colors and school ids`() {
        val replay = replay(home = ReplayTeam(name = "Michigan", logoUrl = "m.png", color = navy, schoolId = 1), away = ReplayTeam(name = "Louisville", logoUrl = "l.png", schoolId = 2))

        assertEquals(Crests(home = Crest("m.png", navy, schoolId = 1), away = Crest("l.png", schoolId = 2)), replay.crests())
    }

    @Test
    fun `one kept before its teams had colors tones the home side as it played`() {
        val replay = replay(home = ReplayTeam(name = "Michigan", logoUrl = "m.png"), away = null, color = red)

        assertEquals(Crests(Crest("m.png", red)), replay.crests())
    }

    @Test
    fun `with no logo on either side there is no picture`() {
        assertNull(replay(home = ReplayTeam(name = "Michigan", logoUrl = null), away = ReplayTeam(name = "Louisville", logoUrl = null)).crests())
    }

    private fun replay(home: ReplayTeam, away: ReplayTeam?, color: ArgbColor? = null) = ListenedItem.Replay(home, away, title = "A game", sport = null, color = color)
}
