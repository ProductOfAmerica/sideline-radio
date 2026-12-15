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
        val dir = File(folder.root, "files")
        val file = SnapshotFile(File(dir, "snapshot.json"), StandardTestDispatcher(testScheduler))
        assertNull(file.read())
        file.write("""{"version":1}""")
        file.write("""{"version":1,"today":null}""")
        assertEquals("""{"version":1,"today":null}""", file.read())
        assertEquals(listOf("snapshot.json"), dir.list()?.toList())
    }

    @Test
    fun `the reminders' list the last release kept is read until a snapshot is written, then deleted`() = runTest {
        val dir = folder.newFolder("files")
        val legacy = File(dir, "reminders.json")
        val file = SnapshotFile(File(dir, "snapshot.json"), StandardTestDispatcher(testScheduler), legacyStarred = legacy)
        assertNull("none kept", file.readLegacyStarred())
        legacy.writeText("[]")
        assertEquals("[]", file.readLegacyStarred())
        file.write("{}")
        assertNull(file.readLegacyStarred())
        assertEquals(listOf("snapshot.json"), dir.list()?.toList())
    }
}
