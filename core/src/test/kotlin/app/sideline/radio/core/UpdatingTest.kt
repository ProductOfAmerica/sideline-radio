package app.sideline.radio.core

import app.sideline.radio.core.NowPlaying.Status
import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.InstallMessage
import app.sideline.radio.rules.InstallStatus
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.rules.PackageFacts
import app.sideline.radio.rules.UpdateFailure
import app.sideline.radio.rules.UpdateState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.time.Instant

private val APK = ApkFile(bytes = 1_000, sha256 = "aa")
private val RELEASE = NewerRelease("0.7.0", APK)
private val INSTALLED = PackageFacts("app.sideline.radio", versionCode = 6_003, signers = setOf("releasekey"))

/** How an update is carried out through its ports. */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdatingTest {
    private val core = MutableStateFlow(stateAt(Instant.parse("2026-12-31T18:00:00Z")))
    private val edges = FakeEdges()

    @Test
    fun `a tap downloads the APK, writes it to a session, checks it and hands it to Android`() = runTest {
        val updating = updating()

        assertTrue(updating.start(RELEASE))
        runCurrent()

        assertEquals(listOf("fetch 0.7.0 aa", "write 41", "commit 41"), edges.calls)
        assertEquals(UpdateState.WithAndroid(RELEASE, session = 41), updating.state.value)
    }

    @Test
    fun `nothing begins without a tap`() = runTest {
        val updating = updating()
        runCurrent()
        edges.newest.value = NewerRelease("0.8.0", APK)
        runCurrent()

        assertEquals(emptyList<String>(), edges.calls)
        assertEquals(UpdateState.Idle, updating.state.value)
    }

    @Test
    fun `a second tap while the download runs begins no second one`() = runTest {
        edges.downloading = CompletableDeferred()
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()
        assertEquals(UpdateState.Downloading(RELEASE, bytes = 500), updating.state.value)

        updating.start(RELEASE)
        runCurrent()
        edges.downloading?.complete(Unit)
        runCurrent()

        assertEquals(listOf("fetch 0.7.0 aa", "write 41", "commit 41"), edges.calls)
    }

    @Test
    fun `a session that holds other bytes than GitHub described is given up, never committed`() = runTest {
        listOf(APK.copy(sha256 = "ab"), APK.copy(bytes = 999)).forEach { other ->
            edges.calls.clear()
            edges.written = other
            val updating = updating()
            updating.start(RELEASE)
            runCurrent()

            assertEquals(listOf("fetch 0.7.0 aa", "write ${edges.sessions}", "abandon ${edges.sessions}", "delete"), edges.calls)
            assertEquals(UpdateState.Failed(RELEASE, UpdateFailure.Damaged), updating.state.value)
        }
    }

    @Test
    fun `an APK of another package, signer or version is given up, never committed`() = runTest {
        val good = checkNotNull(edges.archive)
        listOf(good.copy(packageName = "other"), good.copy(signers = setOf("otherkey")), good.copy(signers = emptySet()), good.copy(versionCode = 6_004)).forEach { bad ->
            edges.calls.clear()
            edges.archive = bad
            val updating = updating()
            updating.start(RELEASE)
            runCurrent()

            assertEquals(listOf("fetch 0.7.0 aa", "write ${edges.sessions}", "abandon ${edges.sessions}", "delete"), edges.calls)
            assertEquals(UpdateState.Failed(RELEASE, UpdateFailure.NotVerified), updating.state.value)
        }
    }

    @Test
    fun `an APK Android cannot read is given up, never committed`() = runTest {
        edges.archive = null
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()

        assertEquals(listOf("fetch 0.7.0 aa", "write 41", "abandon 41", "delete"), edges.calls)
        assertEquals(UpdateState.Failed(RELEASE, UpdateFailure.NotForThisPhone), updating.state.value)
    }

    @Test
    fun `a download or a session that fails is told, and its file deleted`() = runTest {
        edges.downloadFails = UpdateFailure.Unreachable
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()
        assertEquals(UpdateState.Failed(RELEASE, UpdateFailure.Unreachable), updating.state.value)
        assertEquals(listOf("fetch 0.7.0 aa", "delete"), edges.calls)

        edges.calls.clear()
        edges.downloadFails = null
        edges.writeFails = UpdateFailure.NoRoom
        updating.start(RELEASE)
        runCurrent()
        assertEquals(UpdateState.Failed(RELEASE, UpdateFailure.NoRoom), updating.state.value)
        assertEquals(listOf("fetch 0.7.0 aa", "delete"), edges.calls)
    }

    @Test
    fun `GitHub is asked again only after a damaged file, or when nothing is known of the APK`() = runTest {
        val other = NewerRelease("0.7.0", ApkFile(bytes = 1_000, sha256 = "bb"))
        edges.askedAgain = other
        edges.downloadFails = UpdateFailure.Unreachable
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()
        updating.start(RELEASE)
        runCurrent()
        assertEquals("not after a network failure", listOf("fetch 0.7.0 aa", "delete", "fetch 0.7.0 aa", "delete"), edges.calls)

        edges.calls.clear()
        edges.downloadFails = UpdateFailure.Damaged
        updating.start(RELEASE)
        runCurrent()
        edges.downloadFails = null
        edges.written = other.apk ?: APK
        updating.start(RELEASE)
        runCurrent()
        assertEquals(listOf("fetch 0.7.0 aa", "delete", "ask", "fetch 0.7.0 bb", "write 41", "commit 41"), edges.calls)
        assertEquals("the update goes on as GitHub now describes it", UpdateState.WithAndroid(other, session = 41), updating.state.value)

        edges.calls.clear()
        val fresh = updating()
        fresh.start(RELEASE.copy(apk = null))
        runCurrent()
        assertEquals(listOf("ask", "fetch 0.7.0 bb", "write 42", "commit 42"), edges.calls)
    }

    @Test
    fun `an update GitHub says nothing of ends as unreachable`() = runTest {
        val updating = updating()
        updating.start(RELEASE.copy(apk = null))
        runCurrent()
        assertEquals(UpdateFailure.Unreachable, (updating.state.value as UpdateState.Failed).failure)

        edges.askedAgain = RELEASE.copy(apk = null)
        updating.start(RELEASE.copy(apk = null))
        runCurrent()
        assertEquals(UpdateFailure.Unreachable, (updating.state.value as UpdateState.Failed).failure)
        assertEquals(listOf("ask", "delete", "ask", "delete"), edges.calls)
    }

    @Test
    fun `a tap while audio is under way begins nothing`() = runTest {
        val updating = updating()
        playing(Status.Playing)

        assertFalse(updating.start(RELEASE))
        runCurrent()

        assertEquals(emptyList<String>(), edges.calls)
        assertEquals(UpdateState.Idle, updating.state.value)
    }

    @Test
    fun `audio that starts during the download keeps the checked file for a tap once nothing plays`() = runTest {
        edges.downloading = CompletableDeferred()
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()
        playing(Status.Loading)
        edges.downloading?.complete(Unit)
        runCurrent()

        assertEquals("checked, and not committed", listOf("fetch 0.7.0 aa", "write 41", "abandon 41"), edges.calls)
        assertEquals(UpdateState.Held(RELEASE), updating.state.value)
        assertFalse("still playing", updating.start(RELEASE))
        runCurrent()
        assertEquals(UpdateState.Held(RELEASE), updating.state.value)

        playing(Status.Idle)
        runCurrent()
        assertEquals("the silence alone installs nothing", UpdateState.Held(RELEASE), updating.state.value)
        assertTrue(updating.start(RELEASE))
        runCurrent()

        assertEquals("checked again, and not downloaded again", listOf("fetch 0.7.0 aa", "write 41", "abandon 41", "write 42", "commit 42"), edges.calls)
    }

    @Test
    fun `audio is looked at last, right before the commit`() = runTest {
        edges.asChecked = { playing(Status.Playing) }
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()

        assertEquals(listOf("fetch 0.7.0 aa", "write 41", "abandon 41"), edges.calls)
        assertEquals(UpdateState.Held(RELEASE), updating.state.value)
    }

    @Test
    fun `audio that starts while Android has the APK takes it back`() = runTest {
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()
        playing(Status.Loading)
        runCurrent()

        assertEquals(listOf("fetch 0.7.0 aa", "write 41", "commit 41", "abandon 41"), edges.calls)
        assertEquals(UpdateState.Held(RELEASE), updating.state.value)
    }

    @Test
    fun `a session Android does not take is given up and told`() = runTest {
        edges.commitFails = UpdateFailure.Unexplained
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()

        assertEquals(listOf("fetch 0.7.0 aa", "write 41", "commit 41", "abandon 41", "delete"), edges.calls)
        assertEquals(UpdateState.Failed(RELEASE, UpdateFailure.Unexplained), updating.state.value)
    }

    @Test
    fun `a status of any session but the one handed over does nothing`() = runTest {
        val updating = updating()
        InstallStatus.entries.forEach { status -> updating.answered(InstallMessage(session = 41, status)) }
        runCurrent()
        assertEquals("before anything was handed over", UpdateState.Idle, updating.state.value)

        updating.start(RELEASE)
        runCurrent()
        edges.calls.clear()
        InstallStatus.entries.forEach { status -> updating.answered(InstallMessage(session = 40, status)) }
        runCurrent()

        assertEquals(UpdateState.WithAndroid(RELEASE, session = 41), updating.state.value)
        assertEquals(emptyList<String>(), edges.calls)
    }

    @Test
    fun `an installed status changes nothing, as the version that runs next is the proof`() = runTest {
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()
        updating.answered(InstallMessage(session = 41, InstallStatus.Installed))
        runCurrent()

        assertEquals(UpdateState.WithAndroid(RELEASE, session = 41), updating.state.value)
    }

    @Test
    fun `a build that has just taken another's place deletes the APK it came from`() = runTest {
        updating().replaced()
        runCurrent()

        assertEquals(listOf("delete"), edges.calls)
    }

    @Test
    fun `a copy that cannot take releases, or a phone that forbids them, is offered the release without its APK`() = runTest {
        assertEquals(RELEASE, updating().newer.first())

        edges.takesReleases = false
        assertEquals(RELEASE.copy(apk = null), updating().newer.first())

        edges.newest.value = null
        assertEquals(null, updating().newer.first())
    }

    private fun playing(status: Status) = core.update { state -> state.copy(playing = NowPlaying(status = status)) }

    private fun TestScope.updating() = Updating(edges.ports, core, backgroundScope)
}

/** The network and the phone under an update, which record every call in order and answer as each test sets them. */
private class FakeEdges {
    val calls = mutableListOf<String>()
    val newest = MutableStateFlow<NewerRelease?>(RELEASE)

    /** What GitHub answers when asked again; it gives no answer while null. */
    var askedAgain: NewerRelease? = null

    /** Why the download stops; it comes whole while null. */
    var downloadFails: UpdateFailure? = null

    /** Holds the download half way until it is completed. */
    var downloading: CompletableDeferred<Unit>? = null

    var takesReleases = true
    var archive: PackageFacts? = INSTALLED.copy(versionCode = 7_000)

    /** What is found to have been written to a session. */
    var written = APK
    var writeFails: UpdateFailure? = null
    var commitFails: UpdateFailure? = null

    /** Runs within the last check there is before the audio is looked at. */
    var asChecked: () -> Unit = {}

    /** The last session made. */
    var sessions = 40
        private set

    val ports = UpdatePorts(releases(), download(), installer())

    private fun releases() = object : NewestRelease {
        override val newer: Flow<NewerRelease?> = newest

        override suspend fun askAgain(): NewerRelease? {
            calls += "ask"
            return askedAgain ?: throw IOException("No answer")
        }
    }

    private fun download() = object : ApkDownload {
        override suspend fun fetch(version: String, expected: ApkFile, onBytes: (Long) -> Unit) {
            calls += "fetch $version ${expected.sha256}"
            onBytes(expected.bytes / 2)
            downloading?.await()
            downloadFails?.let { failure -> throw UpdateStopped(failure) }
        }

        override suspend fun delete() {
            calls += "delete"
        }
    }

    private fun installer() = object : ApkInstaller {
        override suspend fun takesReleases(): Boolean = this@FakeEdges.takesReleases

        override suspend fun installed(): PackageFacts {
            asChecked()
            return INSTALLED
        }

        override suspend fun downloaded(): PackageFacts? = archive

        override suspend fun write(): WrittenSession {
            writeFails?.let { failure -> throw UpdateStopped(failure) }
            sessions++
            calls += "write $sessions"
            return WrittenSession(sessions, written)
        }

        override fun commit(session: Int) {
            calls += "commit $session"
            commitFails?.let { failure -> throw UpdateStopped(failure) }
        }

        override fun abandon(session: Int) {
            calls += "abandon $session"
        }
    }
}
