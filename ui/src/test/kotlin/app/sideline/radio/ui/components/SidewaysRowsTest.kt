package app.sideline.radio.ui.components

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Test

class SidewaysRowsTest {

    @Test
    fun `a row keeps its scroll through a save, one never drawn since the last included`() {
        val first = SidewaysRows(mapOf("today" to Spot(index = 2, offset = 10), "upcoming" to Spot(index = 4, offset = 0)))
        first.row("today")

        val saved = checkNotNull(with(SidewaysSaver) { SaverScope { true }.save(first) })

        assertEquals(first.spots(), checkNotNull(SidewaysSaver.restore(saved)).spots())
    }

    @Test
    fun `a row starts where it was saved, else at its start`() {
        val rows = SidewaysRows(mapOf("today" to Spot(index = 2, offset = 10)))

        assertEquals(2 to 10, rows.row("today").let { it.firstVisibleItemIndex to it.firstVisibleItemScrollOffset })
        assertEquals(0 to 0, rows.row("upcoming").let { it.firstVisibleItemIndex to it.firstVisibleItemScrollOffset })
    }
}
