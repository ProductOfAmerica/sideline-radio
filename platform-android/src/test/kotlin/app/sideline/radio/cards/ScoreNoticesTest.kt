package app.sideline.radio.cards

import app.sideline.radio.core.ScoreCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

class ScoreNoticesTest {

    private val card = ScoreCard(contentUid = "game", title = "Iowa v Liberty", line = "Final", chip = null, startsAt = null, homeLogo = null, awayLogo = null, promoted = false, over = false)

    @Test
    fun `the chip is empty for a card with none, and left to Android only while it counts down to a start`() {
        assertEquals("", card.shortCriticalText())
        assertNull(card.copy(startsAt = Instant.parse("2026-12-12T19:30:00Z")).shortCriticalText())
        assertEquals("60-58", card.copy(chip = "60-58").shortCriticalText())
    }
}
