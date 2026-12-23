package app.sideline.radio.data

import app.sideline.radio.core.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.time.Instant

class CrashFileTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val now = Instant.parse("2026-12-22T18:00:00Z")
    private val crashes = CrashFile({ File(folder.root, "crash.txt") }, Dispatchers.IO)
    private val passedOn = mutableListOf<Throwable>()

    @Test
    fun `a crash is kept, passed on, and forgotten once reported`() = runTest {
        val error = IllegalStateException("broke")

        keeper(crashes).uncaughtException(Thread.currentThread(), error)

        assertSame(error, passedOn.single())
        val kept = checkNotNull(crashes.last())
        assertEquals("0.6.0", kept.version)
        assertEquals(now, kept.at)
        assertEquals("java.lang.IllegalStateException: broke", kept.trace.lineSequence().first())

        crashes.forget()

        assertNull(crashes.last())
    }

    @Test
    fun `a crash that cannot be written is passed on all the same`() = runTest {
        val unwritable = CrashFile({ File(folder.root, "no-such-folder/crash.txt") }, Dispatchers.IO)

        keeper(unwritable).uncaughtException(Thread.currentThread(), Error("broke"))

        assertEquals(1, passedOn.size)
        assertNull(unwritable.last())
    }

    private fun keeper(file: CrashFile) = CrashKeeper(file, version = { "0.6.0" }, clock = Clock { now }, next = { _, error -> passedOn += error })
}
