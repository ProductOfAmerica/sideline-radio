package app.sideline.radio.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AskingTest {

    @Test
    fun `never asked, or refused once, asks and leaves a refusal alone`() {
        for (event in listOf(switchedOn(askedBefore = false, refusedOnce = false), switchedOn(askedBefore = true, refusedOnce = true))) {
            val asked = NotificationAsking.Idle.after(event)
            assertEquals(AskingTurn(NotificationAsking.Answerable, AskingStep.Ask), asked)
            // Refused for the second time in the dialog: no reason to give any more, and still no settings.
            assertEquals(AskingTurn(NotificationAsking.Idle, AskingStep.Nothing), asked.asking.after(AskingEvent.Answered(PermissionAnswer.Refused, refusedOnce = false)))
        }
    }

    @Test
    fun `asked before with no reason to give, a refusal that leaves none opens the settings`() {
        val asked = NotificationAsking.Idle.after(switchedOn(askedBefore = true, refusedOnce = false))

        assertEquals(AskingTurn(NotificationAsking.MaybeUnseen, AskingStep.Ask), asked)
        assertEquals(AskingTurn(NotificationAsking.Idle, AskingStep.OpenSettings), asked.asking.after(AskingEvent.Answered(PermissionAnswer.Refused, refusedOnce = false)))
        // The dialog showed after all, and was refused: that answer stands.
        assertEquals(AskingTurn(NotificationAsking.Idle, AskingStep.Nothing), asked.asking.after(AskingEvent.Answered(PermissionAnswer.Refused, refusedOnce = true)))
        assertEquals(AskingTurn(NotificationAsking.Idle, AskingStep.Nothing), asked.asking.after(AskingEvent.Answered(PermissionAnswer.Granted, refusedOnce = false)))
    }

    @Test
    fun `switching on again while a request is out asks nothing more, and a cancelled request opens nothing`() {
        for (out in listOf(NotificationAsking.Answerable, NotificationAsking.MaybeUnseen)) {
            assertEquals(AskingTurn(out, AskingStep.Nothing), out.after(switchedOn(askedBefore = true, refusedOnce = false)))
            assertEquals(AskingTurn(NotificationAsking.Idle, AskingStep.Nothing), out.after(AskingEvent.Answered(PermissionAnswer.Cancelled, refusedOnce = false)))
        }
    }

    @Test
    fun `allowed but switched off in Android's settings opens them, and shown already does nothing`() {
        val offThere = switchedOn(askedBefore = true, refusedOnce = false, permissionMissing = false)
        val shown = switchedOn(askedBefore = true, refusedOnce = false, shown = true, permissionMissing = false)

        assertEquals(AskingTurn(NotificationAsking.Idle, AskingStep.OpenSettings), NotificationAsking.Idle.after(offThere))
        assertEquals(AskingTurn(NotificationAsking.Idle, AskingStep.Nothing), NotificationAsking.Idle.after(shown))
    }

    @Test
    fun `an answer with no request out is a fault`() {
        assertThrows(IllegalStateException::class.java) { NotificationAsking.Idle.after(AskingEvent.Answered(PermissionAnswer.Refused, refusedOnce = false)) }
    }

    private fun switchedOn(askedBefore: Boolean, refusedOnce: Boolean, shown: Boolean = false, permissionMissing: Boolean = true) = AskingEvent.SwitchedOn(shown, permissionMissing, askedBefore, refusedOnce)
}
