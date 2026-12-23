package app.sideline.radio.rules

import app.sideline.radio.rules.LoadEvent.Arrived
import app.sideline.radio.rules.LoadEvent.LoadFailed
import app.sideline.radio.rules.LoadEvent.Saved
import org.junit.Assert.assertEquals
import org.junit.Test

class LoadTest {

    @Test
    fun `a failed request with nothing shown is the error`() {
        assertEquals(Load.Failed("offline"), Load.Loading.then(LoadFailed("offline")))
        assertEquals(Load.Failed("again"), Load.Loading.then(LoadFailed("offline"), LoadFailed("again")))
    }

    @Test
    fun `a saved list whose request fails stays, marked`() {
        assertEquals(Load.Loaded("saved", LastRefresh.Failed), Load.Loading.then(Saved("saved"), LoadFailed("offline")))
    }

    @Test
    fun `a loaded list whose refresh fails stays, until a later refresh answers`() {
        val kept = Load.Loading.then(Arrived("first"), LoadFailed("offline"))
        assertEquals(Load.Loaded("first", LastRefresh.Failed), kept)
        assertEquals(Load.Loaded("first", LastRefresh.Failed), kept.then(LoadFailed("still offline")))
        assertEquals(Load.Loaded("second", LastRefresh.Ok), kept.then(Arrived("second")))
    }

    @Test
    fun `a saved copy is taken only before anything else`() {
        for (state in listOf(Load.Loaded("shown", LastRefresh.Ok), Load.Loaded("shown", LastRefresh.Failed), Load.Failed("offline"))) {
            val next = runCatching { state.next(Saved("saved")) }
            assertEquals("$state takes Saved", IllegalStateException::class, next.exceptionOrNull()?.let { it::class })
        }
    }

    @Test
    fun `a list could not load with nothing to show or after a failed refresh, and is owed a try once the network is back`() {
        assertEquals(listOf(false, false, true, true), listOf(Load.Loading, Load.Loaded("shown", LastRefresh.Ok), Load.Loaded("shown", LastRefresh.Failed), Load.Failed("offline")).map { it.couldNotLoad })
        assertEquals(true, owedRetry(missed = true, askedAt = 1, returns = 2))
        assertEquals(false, owedRetry(missed = true, askedAt = 2, returns = 2))
        assertEquals(false, owedRetry(missed = false, askedAt = 1, returns = 2))
    }

    private fun Load<String>.then(vararg events: LoadEvent<String>) = events.fold(this) { state, event -> state.next(event) }
}
