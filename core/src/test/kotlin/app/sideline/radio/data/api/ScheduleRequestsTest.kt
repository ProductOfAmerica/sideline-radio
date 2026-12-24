package app.sideline.radio.data.api

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class ScheduleRequestsTest {

    private val broadcasts = List(4) { index -> ContentItem(contentUid = "broadcast-$index", type = "av", publishDate = Instant.parse("2026-12-05T18:00:00Z") + index.hours) }

    @Test
    fun `a full answer that repeats a broadcast is still cut before its last opening`() {
        val week = scheduledFrom(broadcasts + broadcasts.first(), take = 5)

        assertEquals(Scheduled(broadcasts.dropLast(1), listedUntil = broadcasts.last().publishDate), week)
    }

    @Test
    fun `a short answer that repeats a broadcast is whole, with each once`() {
        val week = scheduledFrom(broadcasts + broadcasts.first(), take = 6)

        assertEquals(Scheduled(broadcasts, listedUntil = null), week)
    }
}
