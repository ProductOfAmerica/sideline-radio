package app.sideline.radio.ui.follow

import app.sideline.radio.core.FollowOffer
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.facts
import app.sideline.radio.data.present
import app.sideline.radio.data.scores.Board
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

private val NOW = Instant.parse("2026-12-12T19:30:00Z")

class FollowableTest {

    private val played = ContentItem(contentUid = "played", type = "av", publishDate = NOW)
    private val previous = ContentItem(contentUid = "previous", type = "av", publishDate = NOW)
    private val row = present(played.facts(), NOW, TimeZone.UTC, Board(), scoresOn = true)

    @Test
    fun `Start is offered once the record of this row is there, and follows that record`() {
        assertEquals(Followable(FollowOffer.Start, played), followable(FollowOffer.Start, row, played))
    }

    @Test
    fun `Start waits while there is no record, or only another row's`() {
        assertNull(followable(FollowOffer.Start, row, fetched = null))
        assertNull(followable(FollowOffer.Start, row, previous))
        assertNull(followable(FollowOffer.Start, row = null, fetched = previous))
    }

    @Test
    fun `Stop needs no record`() {
        val stop = FollowOffer.Stop("played")

        assertEquals(Followable(stop, item = null), followable(stop, row, previous))
    }

    @Test
    fun `nothing offered stays nothing`() {
        assertNull(followable(offer = null, row = row, fetched = played))
    }
}
