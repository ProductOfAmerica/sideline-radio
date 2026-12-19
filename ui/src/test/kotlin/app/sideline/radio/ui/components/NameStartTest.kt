package app.sideline.radio.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals

class NameStartTest {
    @Test
    fun `a name with room for its star stays centered`() {
        assertEquals(expected = 20, actual = nameStart(width = 130, name = 90, trailing = 22))
    }

    @Test
    fun `a name moves left only as far as its star needs`() {
        assertEquals(expected = 13, actual = nameStart(width = 130, name = 95, trailing = 22))
    }

    @Test
    fun `a name with nothing after it is centered`() {
        assertEquals(expected = 17, actual = nameStart(width = 130, name = 95, trailing = 0))
    }
}
