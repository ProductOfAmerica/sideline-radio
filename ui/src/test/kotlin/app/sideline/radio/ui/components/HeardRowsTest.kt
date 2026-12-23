package app.sideline.radio.ui.components

import app.sideline.radio.data.HeardSoFar
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** What a replay's or an episode's row says of what was heard of it. */
class HeardRowsTest {

    @Test
    fun `an item never played leaves its line as it was`() {
        assertEquals("Football · Dec 3", heardLine("Football · Dec 3", null))
    }

    @Test
    fun `what was heard comes first, and stands alone with no line`() {
        assertEquals("Heard · Football · Dec 3", heardLine("Football · Dec 3", HeardSoFar.Whole))
        assertEquals("19 min left · Dec 3", heardLine("Dec 3", HeardSoFar.Part(fraction = 0.5f, left = 18.minutes + 1.seconds)))
        assertEquals("Heard", heardLine("", HeardSoFar.Whole))
    }

    @Test
    fun `time left is in hours and minutes, rounded up`() {
        assertEquals("1 min left", timeLeft(31.seconds))
        assertEquals("1 hr left", timeLeft(59.minutes + 1.seconds))
        assertEquals("1 hr 5 min left", timeLeft(1.hours + 5.minutes))
    }
}
