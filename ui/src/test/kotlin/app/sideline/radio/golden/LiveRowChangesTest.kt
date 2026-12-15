package app.sideline.radio.golden

import org.junit.Test

/**
 * How many of Live's rows read otherwise at each change of the board over the recorded evening (LiveRowChanges.kt),
 * against golden/live-row-changes.txt, written once as GoldenRowsTest's files were.
 */
class LiveRowChangesTest {

    @Test
    fun `Live's rows that read otherwise at each change of the board`() = inGoldenZone {
        assertGolden(name = "live-row-changes.txt", actual = writtenRowChanges(replayed(evening(EVENING_RECORDINGS), EVENING), STARRED))
    }
}
