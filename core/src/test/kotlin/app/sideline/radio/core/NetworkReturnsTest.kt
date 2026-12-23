package app.sideline.radio.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which reports of the default network watch make the lists that failed load again. */
class NetworkReturnsTest {

    @Test
    fun `the network up at the start has not come back until another report has been in between`() {
        val returns = NetworkReturns(upAtStart = "cellular")

        assertFalse("reported by registering", returns.cameBack("cellular"))
        assertTrue(returns.cameBack("wifi"))
        assertTrue("back to the one up at the start", returns.cameBack("cellular"))
    }

    @Test
    fun `a first report of another network counts, and so does the first of a start with none`() {
        val changed = NetworkReturns(upAtStart = "cellular")
        assertTrue(changed.cameBack("wifi"))
        assertTrue(changed.cameBack("cellular"))

        assertTrue(NetworkReturns<String>(upAtStart = null).cameBack("wifi"))
    }
}
