package app.sideline.radio.playback

import org.junit.Assert.assertEquals
import org.junit.Test

/** What an item a car or a voice request sends, with no stream, asks to play. */
class SessionRequestTest {

    @Test
    fun `an id is played, and words are searched for`() {
        assertEquals(SessionRequest.Id("oas:1"), sessionRequest("oas:1", searchQuery = null))
        assertEquals(SessionRequest.Words("iowa"), sessionRequest(mediaId = "", searchQuery = "iowa"))
    }

    @Test
    fun `a request with neither resumes what was played last`() {
        assertEquals(SessionRequest.Resume, sessionRequest(mediaId = "", searchQuery = ""))
        assertEquals(SessionRequest.Resume, sessionRequest(mediaId = "", searchQuery = null))
    }
}
