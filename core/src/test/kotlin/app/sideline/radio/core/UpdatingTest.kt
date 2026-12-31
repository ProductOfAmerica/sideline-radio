package app.sideline.radio.core

import app.sideline.radio.core.NowPlaying.Status
import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.ConfirmScreen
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val APK = ApkFile(bytes = 1_000, sha256 = "aa")
private val RELEASE = NewerRelease("0.7.0", APK)
private const val RELEASE_SIGNER = "releasekey"
private const val INSTALLER = "com.android.packageinstaller"
private val SCREEN = ConfirmScreen(action = "android.content.pm.action.CONFIRM_INSTALL", packageName = INSTALLER)

/** What Android says of session 41 once it lets go of it: the same as of a listener's no. */
private val LET_GO = InstallMessage(session = 41, InstallStatus.Aborted)

private val INSTALLED = PackageFacts("app.sideline.radio", versionCode = 6_003, signers = setOf(RELEASE_SIGNER))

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

        assertEquals(listOf("fetch 0.7.0 aa", "open 41", "write 41", "commit 41"), edges.calls)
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
    fun `a second tap begins no second download, at once or while the first runs`() = runTest {
        edges.downloading = CompletableDeferred()
        val updating = updating()
        updating.start(RELEASE)
        updating.start(RELEASE)
        runCurrent()
        assertEquals(UpdateState.Downloading(RELEASE, bytes = 500), updating.state.value)

        updating.start(RELEASE)
        runCurrent()
        edges.downloading?.complete(Unit)
        runCurrent()

        assertEquals(listOf("fetch 0.7.0 aa", "open 41", "write 41", "commit 41"), edges.calls)
    }

    @Test
    fun `a session that holds other bytes than GitHub described is given up, never committed`() = runTest {
        listOf(APK.copy(sha256 = "ab"), APK.copy(bytes = 999)).forEach { other ->
            edges.calls.clear()
            edges.written = other
            val updating = updating()
            updating.start(RELEASE)
            runCurrent()

            assertEquals(listOf("fetch 0.7.0 aa", "open ${edges.session}", "write ${edges.session}", "abandon ${edges.session}", "delete"), edges.calls)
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

            assertEquals(listOf("fetch 0.7.0 aa", "open ${edges.session}", "write ${edges.session}", "abandon ${edges.session}", "delete"), edges.calls)
            assertEquals(UpdateState.Failed(RELEASE, UpdateFailure.NotVerified), updating.state.value)
        }
    }

    @Test
    fun `sessions left by an earlier process are given up before a new one is opened`() = runTest {
        edges.left = listOf(7, 9)
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()

        assertEquals(listOf("fetch 0.7.0 aa", "abandon 7", "abandon 9", "open 41", "write 41", "commit 41"), edges.calls)
    }

    @Test
    fun `an APK Android cannot read is given up, never committed`() = runTest {
        edges.archive = null
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()

        assertEquals(listOf("fetch 0.7.0 aa", "open 41", "write 41", "abandon 41", "delete"), edges.calls)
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
        edges.openFails = UpdateFailure.NoRoom
        updating.start(RELEASE)
        runCurrent()
        assertEquals(UpdateState.Failed(RELEASE, UpdateFailure.NoRoom), updating.state.value)
        assertEquals(listOf("fetch 0.7.0 aa", "delete"), edges.calls)

        edges.calls.clear()
        edges.openFails = null
        edges.writeFails = UpdateFailure.Unexplained
        updating.start(RELEASE)
        runCurrent()
        assertEquals(UpdateState.Failed(RELEASE, UpdateFailure.Unexplained), updating.state.value)
        assertEquals("a session half written is given up", listOf("fetch 0.7.0 aa", "open 41", "write 41", "abandon 41", "delete"), edges.calls)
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
        assertEquals(listOf("fetch 0.7.0 aa", "delete", "ask", "fetch 0.7.0 bb", "open 41", "write 41", "commit 41"), edges.calls)
        assertEquals("the update goes on as GitHub now describes it", UpdateState.WithAndroid(other, session = 41), updating.state.value)

        edges.calls.clear()
        val fresh = updating()
        fresh.start(RELEASE.copy(apk = null))
        runCurrent()
        assertEquals(listOf("ask", "fetch 0.7.0 bb", "open 42", "write 42", "commit 42"), edges.calls)
    }

    @Test
    fun `GitHub is asked about a damaged file until it answers`() = runTest {
        edges.downloadFails = UpdateFailure.Damaged
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()
        updating.start(RELEASE)
        runCurrent()
        assertEquals("the ask got no answer", UpdateFailure.Unreachable, (updating.state.value as UpdateState.Failed).failure)

        val other = NewerRelease("0.7.0", ApkFile(bytes = 1_000, sha256 = "bb"))
        edges.askedAgain = other
        edges.downloadFails = UpdateFailure.Unreachable
        updating.start(RELEASE)
        runCurrent()
        updating.start(other)
        runCurrent()

        assertEquals(listOf("fetch 0.7.0 aa", "delete", "ask", "delete", "ask", "fetch 0.7.0 bb", "delete", "fetch 0.7.0 bb", "delete"), edges.calls)
    }

    @Test
    fun `a failure is of the release GitHub named last, though nothing of it came`() = runTest {
        edges.downloadFails = UpdateFailure.Damaged
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()

        val later = NewerRelease("0.8.0", ApkFile(bytes = 2_000, sha256 = "bb"))
        edges.askedAgain = later
        edges.nothingComes = true
        edges.downloadFails = UpdateFailure.Unreachable
        updating.start(RELEASE)
        runCurrent()

        assertEquals(UpdateState.Failed(later, UpdateFailure.Unreachable), updating.state.value)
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

        assertEquals("checked, and not committed", listOf("fetch 0.7.0 aa", "open 41", "write 41", "abandon 41"), edges.calls)
        assertEquals(UpdateState.Held(RELEASE), updating.state.value)
        assertFalse("still playing", updating.start(RELEASE))
        runCurrent()
        assertEquals(UpdateState.Held(RELEASE), updating.state.value)

        playing(Status.Idle)
        runCurrent()
        assertEquals("the silence alone installs nothing", UpdateState.Held(RELEASE), updating.state.value)
        assertTrue(updating.start(RELEASE))
        runCurrent()

        assertEquals("checked again, and not downloaded again", listOf("fetch 0.7.0 aa", "open 41", "write 41", "abandon 41", "open 42", "write 42", "commit 42"), edges.calls)
    }

    @Test
    fun `audio is looked at last, right before the commit`() = runTest {
        edges.asChecked = { playing(Status.Playing) }
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()

        assertEquals(listOf("fetch 0.7.0 aa", "open 41", "write 41", "abandon 41"), edges.calls)
        assertEquals(UpdateState.Held(RELEASE), updating.state.value)
    }

    @Test
    fun `audio that starts while Android has the APK takes it back, for a tap once nothing plays`() = runTest {
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()
        playing(Status.Loading)
        runCurrent()

        assertEquals(listOf("fetch 0.7.0 aa", "open 41", "write 41", "commit 41", "abandon 41"), edges.calls)
        // Android goes on with an install it had begun, so the update waits for a tap only once Android has let go of it.
        assertEquals(UpdateState.WithAndroid(RELEASE, session = 41, askedBack = true), updating.state.value)

        updating.answered(LET_GO)
        runCurrent()
        assertEquals(UpdateState.Held(RELEASE), updating.state.value)

        playing(Status.Idle)
        updating.start(RELEASE)
        runCurrent()
        assertEquals("the file is here still", "open 42, write 42, commit 42", edges.calls.takeLast(3).joinToString())
    }

    @Test
    fun `audio takes back what an earlier process left with Android, whose question may still be up`() = runTest {
        edges.left = listOf(7, 9)
        val updating = updating()
        runCurrent()
        assertEquals("without audio it is left to the listener's answer", emptyList<String>(), edges.calls)

        playing(Status.Loading)
        runCurrent()
        assertEquals(listOf("abandon 7", "abandon 9"), edges.calls)
        assertEquals(UpdateState.Idle, updating.state.value)
    }

    @Test
    fun `audio already under way as the updater is built takes back what an earlier process left`() = runTest {
        edges.left = listOf(7)
        playing(Status.Playing)
        updating()
        runCurrent()

        assertEquals(listOf("abandon 7"), edges.calls)
    }

    @Test
    fun `Android's question is opened once, by the app in front, for the session handed over`() = runTest {
        val updating = updating()
        handedOver(updating)
        updating.answered(asks(session = 41))
        runCurrent()
        assertEquals("nothing opens from behind", emptyList<String>(), edges.opened)

        backgroundScope.launch { updating.follow(edges::open) }
        runCurrent()
        assertEquals(listOf("$SCREEN for 41"), edges.opened)
        assertEquals(UpdateState.WithAndroid(RELEASE, session = 41), updating.state.value)

        // As from Android 16 when the developer cannot be checked.
        val second = SCREEN.copy(action = "android.content.pm.action.CONFIRM_DEVELOPER_VERIFICATION")
        updating.answered(asks(session = 41, second))
        runCurrent()
        assertEquals(listOf("$SCREEN for 41", "$second for 41"), edges.opened)
    }

    @Test
    fun `a question of another session, or one that is not Android's, opens nothing`() = runTest {
        val updating = updating()
        backgroundScope.launch { updating.follow(edges::open) }
        handedOver(updating)
        updating.answered(asks(session = 40))
        runCurrent()
        assertEquals(UpdateState.WithAndroid(RELEASE, session = 41), updating.state.value)

        listOf("com.attacker", INSTALLED.packageName).forEachIndexed { index, packageName ->
            updating.answered(asks(session = 41 + index, SCREEN.copy(packageName = packageName)))
            runCurrent()

            assertEquals(UpdateState.Failed(RELEASE, UpdateFailure.Unexplained), updating.state.value)
            assertEquals("commit ${41 + index}, abandon ${41 + index}, delete", edges.calls.takeLast(3).joinToString())
            updating.start(RELEASE)
            runCurrent()
        }
        assertEquals(emptyList<String>(), edges.opened)
    }

    @Test
    fun `a question the phone cannot show ends the update`() = runTest {
        edges.opens = false
        val updating = updating()
        backgroundScope.launch { updating.follow(edges::open) }
        handedOver(updating)
        updating.answered(asks(session = 41))
        runCurrent()

        assertEquals(UpdateState.Failed(RELEASE, UpdateFailure.Unexplained), updating.state.value)
        assertEquals("commit 41, abandon 41, delete", edges.calls.takeLast(3).joinToString())
    }

    @Test
    fun `audio that starts before Android's question is opened takes the APK back`() = runTest {
        val updating = updating()
        handedOver(updating)
        updating.answered(asks(session = 41))
        runCurrent()
        // In the same turn as the app comes to the front, so that only the look right before the screen can see it.
        playing(Status.Playing)
        backgroundScope.launch { updating.follow(edges::open) }
        runCurrent()

        assertEquals(emptyList<String>(), edges.opened)
        assertEquals(UpdateState.WithAndroid(RELEASE, session = 41, askedBack = true), updating.state.value)
        assertEquals("commit 41, abandon 41", edges.calls.takeLast(2).joinToString())
    }

    @Test
    fun `audio that starts while Android's question is up takes the APK back`() = runTest {
        val updating = updating()
        backgroundScope.launch { updating.follow(edges::open) }
        handedOver(updating)
        updating.answered(asks(session = 41))
        runCurrent()
        assertEquals(1, edges.opened.size)
        playing(Status.Loading)
        runCurrent()

        assertEquals("commit 41, abandon 41", edges.calls.takeLast(2).joinToString())
        updating.answered(LET_GO)
        runCurrent()
        assertEquals(UpdateState.Held(RELEASE), updating.state.value)
    }

    @Test
    fun `an APK asked back is offered again when Android says nothing of it`() = runTest {
        val updating = updating()
        backgroundScope.launch { updating.follow(edges::open) }
        handedOver(updating)
        playing(Status.Loading)
        advanceTimeBy(10.seconds)

        assertEquals(UpdateState.WithAndroid(RELEASE, session = 41, overdue = true, askedBack = true), updating.state.value)
    }

    @Test
    fun `the listener's no goes back to the offer`() = runTest {
        val updating = updating()
        handedOver(updating)
        updating.answered(InstallMessage(session = 41, InstallStatus.Aborted))
        runCurrent()

        assertEquals(UpdateState.Idle, updating.state.value)
        assertEquals("commit 41, abandon 41, delete", edges.calls.takeLast(3).joinToString())
    }

    @Test
    fun `an update Android leaves without an answer is offered again, counted while the app is in front`() = runTest {
        val updating = updating()
        handedOver(updating)
        advanceTimeBy(1.hours)
        assertEquals("the app was not on screen", UpdateState.WithAndroid(RELEASE, session = 41), updating.state.value)

        // In front, then left for Android's screen, then back.
        val front = backgroundScope.launch { updating.follow(edges::open) }
        advanceTimeBy(5.seconds)
        front.cancel()
        advanceTimeBy(1.hours)
        assertEquals(UpdateState.WithAndroid(RELEASE, session = 41), updating.state.value)
        backgroundScope.launch { updating.follow(edges::open) }
        advanceTimeBy(5.seconds)
        assertEquals("a few seconds, from the return", UpdateState.WithAndroid(RELEASE, session = 41), updating.state.value)
        advanceTimeBy(5.seconds)
        assertEquals(UpdateState.WithAndroid(RELEASE, session = 41, overdue = true), updating.state.value)

        assertTrue(updating.start(RELEASE))
        runCurrent()
        assertEquals("the file is here still", listOf("fetch 0.7.0 aa", "open 41", "write 41", "commit 41", "abandon 41", "open 42", "write 42", "commit 42"), edges.calls)
        assertEquals(UpdateState.WithAndroid(RELEASE, session = 42), updating.state.value)
    }

    @Test
    fun `an answer that comes after all is still heard`() = runTest {
        val updating = updating()
        backgroundScope.launch { updating.follow(edges::open) }
        handedOver(updating)
        advanceTimeBy(10.seconds)
        assertEquals(UpdateState.WithAndroid(RELEASE, session = 41, overdue = true), updating.state.value)

        updating.answered(InstallMessage(session = 41, InstallStatus.DeveloperUnregistered))
        runCurrent()

        assertEquals(UpdateState.Failed(RELEASE, UpdateFailure.DeveloperUnregistered), updating.state.value)
    }

    @Test
    fun `a session Android does not take is given up and told`() = runTest {
        edges.commitFails = UpdateFailure.Unexplained
        val updating = updating()
        updating.start(RELEASE)
        runCurrent()

        assertEquals(listOf("fetch 0.7.0 aa", "open 41", "write 41", "commit 41", "abandon 41", "delete"), edges.calls)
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
    fun `a build that has just taken another's place gives up what that left with Android, and deletes the APK it came from`() = runTest {
        edges.left = listOf(7)
        updating().replaced()
        runCurrent()

        assertEquals(listOf("abandon 7", "delete"), edges.calls)
    }

    @Test
    fun `only a copy signed with the releases' key, on a phone that allows it, is offered the APK`() = runTest {
        assertEquals(RELEASE, updating().newer.first())

        edges.forbidden = true
        assertEquals("a policy forbids it", RELEASE.copy(apk = null), updating().newer.first())

        edges.forbidden = false
        listOf(setOf("debugkey"), setOf(RELEASE_SIGNER, "debugkey"), emptySet()).forEach { signers ->
            edges.installed = INSTALLED.copy(signers = signers)
            assertEquals("$signers", RELEASE.copy(apk = null), updating().newer.first())
        }
        edges.newest.value = null
        assertEquals(null, updating().newer.first())
    }

    /** Has [updating] download, check and commit the release, in session 41. */
    private fun TestScope.handedOver(updating: Updating) {
        updating.start(RELEASE)
        runCurrent()
        assertEquals(UpdateState.WithAndroid(RELEASE, session = 41), updating.state.value)
    }

    private fun asks(session: Int, screen: ConfirmScreen = SCREEN) = InstallMessage(session, InstallStatus.AsksListener, action = screen.action, packageName = screen.packageName)

    private fun playing(status: Status) = core.update { state -> state.copy(playing = NowPlaying(status = status)) }

    private fun TestScope.updating() = Updating(edges.ports, RELEASE_SIGNER, core, backgroundScope)
}

/** The network and the phone under an update, which record every call in order and answer as each test sets them. */
private class FakeEdges {
    val calls = mutableListOf<String>()
    val newest = MutableStateFlow<NewerRelease?>(RELEASE)

    /** What GitHub answers when asked again; it gives no answer while null. */
    var askedAgain: NewerRelease? = null

    /** Why the download stops, half way or before the first byte; it comes whole while null. */
    var downloadFails: UpdateFailure? = null
    var nothingComes = false

    /** Holds the download half way until it is completed. */
    var downloading: CompletableDeferred<Unit>? = null

    var forbidden = false
    var installed = INSTALLED
    var archive: PackageFacts? = INSTALLED.copy(versionCode = 7_000)

    /** What is found to have been written to a session. */
    var written = APK
    var openFails: UpdateFailure? = null
    var writeFails: UpdateFailure? = null
    var commitFails: UpdateFailure? = null

    /** Runs within the last check there is before the audio is looked at. */
    var asChecked: () -> Unit = {}

    /** The sessions an earlier process left, and the last one opened. */
    var left = emptyList<Int>()
    var session = 40
        private set

    /** Android's screens opened, each with its session, and whether the phone can open one. */
    val opened = mutableListOf<String>()
    var opens = true

    val ports = UpdatePorts(releases(), download(), installer())

    fun open(screen: ConfirmScreen, session: Int): Boolean {
        opened += "$screen for $session"
        return opens
    }

    private fun releases() = object : NewestRelease {
        override val newerPublished: Flow<NewerRelease?> = newest

        override suspend fun askAgain(): NewerRelease? {
            calls += "ask"
            return askedAgain ?: throw IOException("No answer")
        }
    }

    private fun download() = object : ApkDownload {
        override suspend fun fetch(version: String, expected: ApkFile, onBytes: (Long) -> Unit) {
            calls += "fetch $version ${expected.sha256}"
            if (!nothingComes) onBytes(expected.bytes / 2)
            downloading?.await()
            downloadFails?.let { failure -> throw UpdateStopped(failure) }
        }

        override suspend fun delete() {
            calls += "delete"
        }
    }

    private fun installer() = object : ApkInstaller {
        override val ownPackage: String = INSTALLED.packageName

        override fun installsForbidden(): Boolean = forbidden

        override suspend fun installed(): PackageFacts {
            asChecked()
            return installed
        }

        override suspend fun downloaded(): PackageFacts? = archive

        override fun sessions(): List<Int> = left

        override suspend fun open(): Int {
            openFails?.let { failure -> throw UpdateStopped(failure) }
            session++
            calls += "open $session"
            return session
        }

        override suspend fun write(session: Int): ApkFile {
            calls += "write $session"
            writeFails?.let { failure -> throw UpdateStopped(failure) }
            return written
        }

        override fun commit(session: Int) {
            calls += "commit $session"
            commitFails?.let { failure -> throw UpdateStopped(failure) }
        }

        override fun abandon(session: Int) {
            calls += "abandon $session"
            left -= session
        }

        // This app counts as one here, as on a phone that ships it.
        override fun isSystemApp(packageName: String): Boolean = packageName == INSTALLER || packageName == ownPackage
    }
}
