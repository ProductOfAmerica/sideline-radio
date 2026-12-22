package app.sideline.radio.ui

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class RemindersWantedTest {

    @Test
    fun `there is something to remind of only with reminders on and a team starred, and it waits while drive mode is up`() = runTest {
        suspend fun wanted(switchedOn: Boolean, teams: Set<String>, driving: Boolean) = remindersWanted(flowOf(switchedOn), flowOf(teams), flowOf(driving)).first()

        assertEquals(true, wanted(switchedOn = true, teams = setOf("oas-1"), driving = false))
        assertEquals(false, wanted(switchedOn = false, teams = setOf("oas-1"), driving = false))
        assertEquals(false, wanted(switchedOn = true, teams = emptySet(), driving = false))
        assertEquals(false, wanted(switchedOn = true, teams = setOf("oas-1"), driving = true))
    }
}
