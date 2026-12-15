package app.sideline.radio.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AtomicMapTest {

    @Test
    fun `a map gets, sets and removes, and getOrPut keeps the first value`() {
        val map = AtomicMap<Int, String>()
        assertNull(map[1])
        map[1] = "one"
        assertEquals("one", map[1])
        assertEquals("one", map.getOrPut(1) { "other" })
        assertEquals("two", map.getOrPut(2) { "two" })
        assertEquals("two", map.remove(2))
        assertNull(map.remove(2))
        assertNull(map[2])
    }

    @Test
    fun `at once from many threads, each value is made one place and a counter never repeats`() = runBlocking {
        val map = AtomicMap<Int, Int>()
        val counter = Counter()

        val numbers = (1..2_000).map { async(Dispatchers.Default) { map.getOrPut(it % 10) { counter.next().toInt() } to counter.next() } }.awaitAll()

        assertEquals(10, (0 until 10).count { map[it] != null })
        assertEquals(numbers.size, numbers.map { it.second }.toSet().size)
        for (key in 0 until 10) assertEquals(1, numbers.filterIndexed { index, _ -> (index + 1) % 10 == key }.map { it.first }.toSet().size)
    }
}
