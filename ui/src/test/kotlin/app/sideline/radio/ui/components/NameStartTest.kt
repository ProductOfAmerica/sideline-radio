package app.sideline.radio.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class NameStartTest {
    @Test
    fun `a name with room for its star stays centered`() {
        assertEquals(25, nameStart(width = 130, name = 80, trailing = 22))
    }

    @Test
    fun `a name moves left only as far as its star needs`() {
        assertEquals(13, nameStart(width = 130, name = 95, trailing = 22))
    }

    @Test
    fun `a name with nothing after it is centered`() {
        assertEquals(17, nameStart(width = 130, name = 95, trailing = 0))
    }
}
