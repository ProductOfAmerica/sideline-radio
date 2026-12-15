package app.sideline.radio.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LatestWinsTest {

    @Test
    fun `a fetch for a key cancels the one under way for it, whose answer is never shown`() = runTest {
        val fetches = LatestWins<String>(backgroundScope)
        val shown = mutableListOf<String>()
        val first = CompletableDeferred<String>()
        val second = CompletableDeferred<String>()

        val older = fetches.run("replays", fetch = { first.await() }) { answer -> shown += answer }
        runCurrent()
        fetches.run("replays", fetch = { second.await() }) { answer -> shown += answer }
        first.complete("older")
        second.complete("newer")
        runCurrent()

        assertTrue(older.isCancelled)
        assertEquals(listOf("newer"), shown)
    }

    @Test
    fun `fetches for different keys leave each other alone`() = runTest {
        val fetches = LatestWins<String>(backgroundScope)
        val shown = mutableListOf<String>()
        val page = CompletableDeferred<String>()
        val older = CompletableDeferred<String>()

        fetches.run("first page", fetch = { page.await() }) { answer -> shown += answer }
        fetches.run("older page", fetch = { older.await() }) { answer -> shown += answer }
        runCurrent()
        older.complete("older page")
        page.complete("first page")
        runCurrent()

        assertEquals(listOf("older page", "first page"), shown)
    }

    @Test
    fun `a fetch cancelled for its key shows nothing, and the key takes a new fetch`() = runTest {
        val fetches = LatestWins<String>(backgroundScope)
        val shown = mutableListOf<String>()

        val cancelled = fetches.run("older page", fetch = { CompletableDeferred<String>().await() }) { answer -> shown += answer }
        runCurrent()
        fetches.cancel("older page")
        runCurrent()
        fetches.run("older page", fetch = { "asked again" }) { answer -> shown += answer }
        runCurrent()

        assertTrue(cancelled.isCancelled)
        assertEquals(listOf("asked again"), shown)
    }

    @Test
    fun `a replaced fetch that swallows its cancel and still answers shows nothing`() = runTest {
        val fetches = LatestWins<String>(backgroundScope)
        val shown = mutableListOf<String>()

        fetches.run("search", fetch = { runCatching { CompletableDeferred<String>().await() }.getOrElse { "older, after its cancel" } }) { answer -> shown += answer }
        runCurrent()
        fetches.run("search", fetch = { "newer" }) { answer -> shown += answer }
        runCurrent()

        assertEquals(listOf("newer"), shown)
    }
}
