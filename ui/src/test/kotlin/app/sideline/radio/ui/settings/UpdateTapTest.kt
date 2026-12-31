package app.sideline.radio.ui.settings

import app.sideline.radio.core.ApkDownload
import app.sideline.radio.core.ApkInstaller
import app.sideline.radio.core.CoreState
import app.sideline.radio.core.NewestRelease
import app.sideline.radio.core.NowPlaying
import app.sideline.radio.core.UpdatePorts
import app.sideline.radio.core.Updating
import app.sideline.radio.core.stateAt
import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.rules.UpdateState
import app.sideline.radio.ui.components.Notice
import app.sideline.radio.ui.components.Notices
import app.sideline.radio.ui.startFromNotice
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy
import kotlin.time.Instant

/** What a tap on an update's button does, from Settings and from the notice alike. */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateTapTest {
    private val release = NewerRelease("0.7.0", ApkFile(bytes = 1_000, sha256 = "aa"))
    private val quiet = stateAt(Instant.parse("2026-12-31T18:00:00Z"))
    private val notices = Notices()

    @Test
    fun `while something plays it starts nothing, and says to stop listening first`() = runTest {
        val updating = updating(quiet.copy(playing = NowPlaying(status = NowPlaying.Status.Playing)))

        updating.startOrSay(release, notices)
        runCurrent()

        assertEquals("Updating closes the app, so stop listening first.", (notices.current as Notice.Showing).text)
        assertEquals(UpdateState.Idle, updating.state.value)
    }

    @Test
    fun `while nothing plays it starts the update, and says nothing over it`() = runTest {
        val updating = updating(quiet)

        updating.startOrSay(release, notices)
        runCurrent()

        assertEquals(Notice.Hidden, notices.current)
        assertEquals(UpdateState.Downloading(release, bytes = 0), updating.state.value)
    }

    @Test
    fun `the notice's button opens Settings, where the progress is, and starts the update`() = runTest {
        val updating = updating(quiet)
        var opened = 0

        updating.startFromNotice(release, notices, openSettings = { opened++ })
        runCurrent()

        assertEquals(1, opened)
        assertEquals(UpdateState.Downloading(release, bytes = 0), updating.state.value)
    }

    private fun TestScope.updating(state: CoreState) = Updating(UpdatePorts(NothingNewer, EndlessDownload, NothingLeft), releaseSigner = "aa", MutableStateFlow(state), backgroundScope)

    private object NothingNewer : NewestRelease {
        override val newerPublished: Flow<NewerRelease?> = emptyFlow()

        override suspend fun askAgain(): NewerRelease? = null
    }

    private object EndlessDownload : ApkDownload {
        override suspend fun fetch(version: String, expected: ApkFile, onBytes: (Long) -> Unit) = awaitCancellation()

        override suspend fun delete() = Unit
    }

    /** An installer that has no session of an earlier process, which is all that may be asked of it here. */
    private object NothingLeft : ApkInstaller by untouched() {
        override fun sessions(): List<Int> = emptyList()
    }
}

/** A port that fails the test when anything is asked of it. */
private inline fun <reified T : Any> untouched(): T = T::class.java.cast(Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} was called") })
