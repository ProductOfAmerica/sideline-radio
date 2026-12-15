package app.sideline.radio.lists

import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import app.sideline.radio.rules.LoadEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** When Search asks the service for a query, and what it keeps of the answers. */
class SearchQueryTest {

    private val louisvilleAsked = Searched.For("louisville", Load.Loading, Load.Loading)

    @Test
    fun `a query is the trimmed text in lower case, and asks nothing under three characters`() {
        assertNull(searchTerm(""))
        assertNull(searchTerm("Lo"))
        assertNull(searchTerm("  lo  "))
        assertEquals("lou", searchTerm("  Lou "))
        assertEquals("louisville", searchTerm("Louisville"))
    }

    @Test
    fun `typing asks after a pause, the search key at once`() {
        assertEquals(500.milliseconds, SEARCH_PAUSE)
        assertEquals(Asking.After("louisville", SEARCH_PAUSE), whenAsked("louisville", Searched.None, Trigger.Typing))
        assertEquals(Asking.After("louisville", Duration.ZERO), whenAsked("louisville", Searched.None, Trigger.SearchKey))
        // Typing on past the query asked last.
        assertEquals(Asking.After("louisvil", SEARCH_PAUSE), whenAsked("louisvil", louisvilleAsked, Trigger.Typing))
    }

    @Test
    fun `a query too short is never asked, nor the one asked last, whatever its answers`() {
        for (trigger in Trigger.entries) {
            assertEquals(Asking.No, whenAsked(null, Searched.None, trigger))
            assertEquals(Asking.No, whenAsked("louisville", louisvilleAsked, trigger))
            val failed = Searched.For("louisville", Load.Failed("offline"), Load.Loaded(emptyList(), LastRefresh.Ok))
            assertEquals(Asking.No, whenAsked("louisville", failed, trigger))
        }
    }

    @Test
    fun `a new query starts loading both groups and drops the older query's answers`() {
        val asked = Searched.None.next(SearchEvent.Asked("lou"))
        assertEquals(Searched.For("lou", Load.Loading, Load.Loading), asked)

        val answered = asked.next(SearchEvent.BroadcastsLoaded("lou", LoadEvent.Arrived(emptyList())))
        assertEquals(Searched.For("lou", Load.Loaded(emptyList(), LastRefresh.Ok), Load.Loading), answered)

        assertEquals(louisvilleAsked, answered.next(SearchEvent.Asked("louisville")))
    }

    @Test
    fun `an answer for another query than the last, or the last asked again, is a mistake`() {
        assertThrows(IllegalStateException::class.java) { louisvilleAsked.next(SearchEvent.BroadcastsLoaded("lou", LoadEvent.Arrived(emptyList()))) }
        assertThrows(IllegalStateException::class.java) { louisvilleAsked.next(SearchEvent.EpisodesLoaded("lou", LoadEvent.Arrived(emptyList()))) }
        assertThrows(IllegalStateException::class.java) { Searched.None.next(SearchEvent.EpisodesLoaded("lou", LoadEvent.Arrived(emptyList()))) }
        assertThrows(IllegalStateException::class.java) { louisvilleAsked.next(SearchEvent.Asked("louisville")) }
    }
}
