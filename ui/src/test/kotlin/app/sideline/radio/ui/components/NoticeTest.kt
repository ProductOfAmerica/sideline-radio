package app.sideline.radio.ui.components

import app.sideline.radio.ui.components.NoticeEvent.Expired
import app.sideline.radio.ui.components.NoticeEvent.Shown
import org.junit.Assert.assertEquals
import org.junit.Test

class NoticeTest {

    @Test
    fun `a notice shows until its time runs out`() {
        assertEquals(Notice.Showing("Starts at 8:00 pm", 1), Notice.Hidden.then(Shown("Starts at 8:00 pm", 1)))
        assertEquals(Notice.Hidden, Notice.Hidden.then(Shown("Starts at 8:00 pm", 1), Expired(1)))
    }

    @Test
    fun `a second notice replaces the first, and the first one's time no longer hides it`() {
        val replaced = Notice.Hidden.then(Shown("Starts at 8:00 pm", 1), Shown("Starts Sat 7:30 pm", 2))
        assertEquals(Notice.Showing("Starts Sat 7:30 pm", 2), replaced)
        assertEquals(Notice.Showing("Starts Sat 7:30 pm", 2), replaced.then(Expired(1)))
        assertEquals(Notice.Hidden, replaced.then(Expired(1), Expired(2)))
    }

    @Test
    fun `a tap on a notice's button runs its action once and hides it, and one for a replaced notice does nothing`() {
        var runs = 0
        val notices = Notices()
        notices.show("Removed", NoticeAction("Undo") { runs++ })

        notices.take(serial = 0)
        assertEquals(0, runs)
        notices.take(serial = 1)
        notices.take(serial = 1)

        assertEquals(1, runs)
        assertEquals(Notice.Hidden, notices.current)
    }

    @Test
    fun `nothing runs out when nothing is shown`() {
        val next = runCatching { Notice.Hidden.after(Expired(1)) }
        assertEquals(IllegalStateException::class, next.exceptionOrNull()?.let { it::class })
    }

    private fun Notice.then(vararg events: NoticeEvent) = events.fold(this) { state, event -> state.after(event) }
}
