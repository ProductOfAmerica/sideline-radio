package app.sideline.radio.ui.live

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepPlaceTest {

    private val before = mapOf("starts" to "later", "stays" to "onAir")
    private val after = mapOf("starts" to "onAir", "stays" to "onAir", "new" to "later")

    @Test
    fun `only a row under another section than before has moved`() {
        assertTrue(movedSection(row = "starts", before = before, after = after))
        assertFalse(movedSection(row = "stays", before = before, after = after))
    }

    @Test
    fun `a key that is no row of both lists has not moved`() {
        for (key in listOf("new", "header", null)) assertFalse("$key", movedSection(row = key, before = before, after = after))
    }
}
