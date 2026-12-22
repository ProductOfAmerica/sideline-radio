package app.sideline.radio.ui.components

import app.sideline.radio.data.Chip
import app.sideline.radio.data.conferenceOf
import app.sideline.radio.data.sportOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedChipTest {

    @Test
    fun `a chosen chip comes back from the string saved state keeps`() {
        val chips = listOf(Chip.SportChip(checkNotNull(sportOf("mbball"))), Chip.ConferenceChip(checkNotNull(conferenceOf("mid-americ"))))

        assertEquals(chips, chips.map { savedChip(it.savedName) })
        assertEquals(listOf("sport:mbball", "conference:mid-americ"), chips.map { it.savedName })
    }

    @Test
    fun `none, or a key the app no longer lists, is no chip`() {
        assertNull(savedChip(null))
        assertNull(savedChip("sport:general"))
        assertNull(savedChip("conference:gone"))
    }
}
