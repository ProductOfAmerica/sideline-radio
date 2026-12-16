package app.sideline.radio.data

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SnapshotFileTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `reads none before the first write, then the text written last, with nothing left beside it`() = runTest {
        val directory = File(folder.root, "files")
        val file = SnapshotFile(File(directory, "snapshot.json"), StandardTestDispatcher(testScheduler))
        assertNull(file.read())
        file.write("""{"version":1}""")
        file.write("""{"version":1,"today":null}""")
        assertEquals("""{"version":1,"today":null}""", file.read())
        assertEquals(listOf("snapshot.json"), directory.list()?.toList())
    }
}
