package app.sideline.radio.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** When the last of a play button's lookups ends its hold on the foreground. */
class ResumptionsTest {

    private val resumptions = Resumptions()

    @Test
    fun `a lookup a second press beat leaves the hold to the second`() {
        resumptions.began()
        resumptions.began()

        assertNull(resumptions.ended(found = false, loaded = false))
        assertEquals(false, resumptions.ended(found = true, loaded = false))
    }

    @Test
    fun `the button is abandoned when the last lookup finds nothing and nothing is loaded`() {
        resumptions.began()
        assertEquals(true, resumptions.ended(found = false, loaded = false))

        resumptions.began()
        assertEquals(false, resumptions.ended(found = false, loaded = true))
    }
}
