package app.sideline.radio.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class CarRowsTest {

    @Test
    fun `the marked car keeps its row, on, while it is away`() {
        assertEquals(listOf(CarRow("Honda Accord", isCar = true)), carRows(car = "Honda Accord", connected = emptySet()))
    }

    @Test
    fun `the marked car is one row, on, while it is connected`() {
        assertEquals(listOf(CarRow("Honda Accord", isCar = true)), carRows(car = "Honda Accord", connected = setOf("Honda Accord")))
    }

    @Test
    fun `another connected output is off and under the marked car`() {
        assertEquals(
            listOf(CarRow("Honda Accord", isCar = true), CarRow("JBL Flip 6", isCar = false)),
            carRows(car = "Honda Accord", connected = setOf("JBL Flip 6", "Honda Accord")),
        )
    }

    @Test
    fun `with no car marked each connected output is off, by name`() {
        assertEquals(
            listOf(CarRow("Honda Accord", isCar = false), CarRow("JBL Flip 6", isCar = false)),
            carRows(car = null, connected = setOf("JBL Flip 6", "Honda Accord")),
        )
    }

    @Test
    fun `no car and nothing connected has no rows`() {
        assertEquals(emptyList<CarRow>(), carRows(car = null, connected = emptySet()))
    }
}
