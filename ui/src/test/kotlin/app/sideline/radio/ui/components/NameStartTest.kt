package app.sideline.radio.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NameStartTest {
    @Test
    fun `a name with room for its star stays under the middle of its disc`() {
        assertEquals(25, nameStart(center = 65, name = 80, trailing = 22, room = 130))
    }

    @Test
    fun `a name moves left only as far as its star needs`() {
        assertEquals(13, nameStart(center = 65, name = 95, trailing = 22, room = 130))
    }

    @Test
    fun `a name with nothing after it stays under the middle of its disc`() {
        assertEquals(18, nameStart(center = 65, name = 95, trailing = 0, room = 130))
    }

    @Test
    fun `a name wider than its disc's side reaches toward the other team`() {
        assertEquals(0, nameStart(center = 50, name = 120, trailing = 22, room = 160))
        assertEquals(40, nameStart(center = 110, name = 120, trailing = 0, room = 160))
    }

    @Test
    fun `a name takes the width of its longer line, and breaks no word`() {
        val width = { text: String -> text.length }
        assertEquals("Washington".length, twoLineWidth(listOf("Washington"), width))
        assertEquals("Kentucky".length, twoLineWidth(listOf("Western", "Kentucky"), width))
        assertEquals("Valley State".length, twoLineWidth(listOf("Mississippi", "Valley", "State"), width))
    }

    @Test
    fun `a name is as narrow as the best of all its breaks makes it`() {
        val width = { text: String -> text.length }
        // An empty word is what two spaces in a row leave.
        val choices = listOf("", "A", "State", "Mississippi")
        val twoWords = choices.flatMap { first -> choices.map { second -> listOf(first, second) } }
        val threeWords = twoWords.flatMap { words -> choices.map { word -> words + word } }
        val fourWords = threeWords.flatMap { words -> choices.map { word -> words + word } }
        for (words in twoWords + threeWords + fourWords) {
            val narrowest = (1..<words.size).minOf { first -> maxOf(width(words.take(first).joinToString(" ")), width(words.drop(first).joinToString(" "))) }
            assertEquals("$words", narrowest, twoLineWidth(words, width))
        }
    }

    @Test
    fun `a name of very many words is measured only a few times`() {
        var measured = 0
        val narrowest = twoLineWidth(List(10_000) { "a" }) { text ->
            measured++
            text.length
        }

        assertEquals(9_999, narrowest)
        assertTrue("measured $measured times", measured <= 40)
    }
}
