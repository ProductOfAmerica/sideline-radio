package app.sideline.radio.rules

import app.sideline.radio.rules.UpdateState.Checking
import app.sideline.radio.rules.UpdateState.Downloading
import app.sideline.radio.rules.UpdateState.Failed
import app.sideline.radio.rules.UpdateState.Held
import app.sideline.radio.rules.UpdateState.Idle
import app.sideline.radio.rules.UpdateState.WithAndroid
import app.sideline.radio.rules.UpdateStep.Abandon
import app.sideline.radio.rules.UpdateStep.Delete
import app.sideline.radio.rules.UpdateStep.Download
import app.sideline.radio.rules.UpdateStep.Install
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SESSION = 41

/** Every change of an update, and what is carried out for it. */
class UpdateStateTest {
    private val release = NewerRelease("0.7.0", ApkFile(bytes = 1_000, sha256 = "aa"))
    private val later = NewerRelease("0.8.0", ApkFile(bytes = 2_000, sha256 = "bb"))

    private val underWay = listOf(Downloading(release, bytes = 10), Checking(release), WithAndroid(release, SESSION))
    private val ended = UpdateFailure.entries.map { failure -> Failed(release, failure) }
    private val states = listOf(Idle, Held(release)) + underWay + ended

    @Test
    fun `an update goes from the tap over the download and the checks to Android`() {
        val tapped = Idle.after(UpdateEvent.Tapped(release))
        assertEquals(UpdateTurn(Downloading(release, bytes = 0), listOf(Download(release, askAgain = false))), tapped)

        val half = tapped.state.after(UpdateEvent.Progressed(release, bytes = 500))
        assertEquals(UpdateTurn(Downloading(release, bytes = 500)), half)

        val here = half.state.after(UpdateEvent.Downloaded)
        assertEquals(UpdateTurn(Checking(release), listOf(Install(release))), here)

        assertEquals(UpdateTurn(WithAndroid(release, SESSION)), here.state.after(UpdateEvent.HandedOver(SESSION)))
    }

    @Test
    fun `a second tap while an update runs changes nothing`() {
        underWay.forEach { state -> assertEquals(UpdateTurn(state), state.after(UpdateEvent.Tapped(later))) }
    }

    @Test
    fun `a download goes on with what GitHub said when asked again`() {
        assertEquals(UpdateTurn(Downloading(later, bytes = 1)), Downloading(release, bytes = 0).after(UpdateEvent.Progressed(later, bytes = 1)))
    }

    @Test
    fun `whatever stops a download or the checks is told, and the file goes`() {
        UpdateFailure.entries.forEach { failure ->
            listOf(Downloading(release, bytes = 10), Checking(release)).forEach { state ->
                assertEquals(UpdateTurn(Failed(release, failure), listOf(Delete)), state.after(UpdateEvent.Stopped(failure)))
            }
        }
    }

    @Test
    fun `audio under way holds the checked file for the next tap, which installs that file`() {
        assertEquals(UpdateTurn(Held(release)), Checking(release).after(UpdateEvent.HeldBack))
        assertEquals(UpdateTurn(Checking(release), listOf(Install(release))), Held(release).after(UpdateEvent.Tapped(release)))
    }

    @Test
    fun `a tap on a release that came out since the held one downloads the later`() {
        assertEquals(UpdateTurn(Downloading(later, bytes = 0), listOf(Download(later, askAgain = false))), Held(release).after(UpdateEvent.Tapped(later)))
        // The same version, with another file.
        val replaced = release.copy(apk = later.apk)
        assertEquals(UpdateTurn(Downloading(replaced, bytes = 0), listOf(Download(replaced, askAgain = false))), Held(release).after(UpdateEvent.Tapped(replaced)))
    }

    @Test
    fun `audio that starts while Android has the APK takes it back`() {
        assertEquals(UpdateTurn(Held(release), listOf(Abandon(SESSION))), WithAndroid(release, SESSION).after(UpdateEvent.AudioStarted(SESSION)))
    }

    @Test
    fun `Android's refusal ends the update, its session and its file`() {
        UpdateFailure.entries.forEach { failure ->
            assertEquals(UpdateTurn(Failed(release, failure), listOf(Abandon(SESSION), Delete)), WithAndroid(release, SESSION).after(UpdateEvent.Refused(SESSION, failure)))
        }
    }

    @Test
    fun `nothing said of another session changes anything, in any state`() {
        val ofAnother = listOf(UpdateEvent.AudioStarted(SESSION + 1), UpdateEvent.Refused(SESSION + 1, UpdateFailure.Unexplained))

        states.forEach { state -> ofAnother.forEach { event -> assertEquals("$event in $state", UpdateTurn(state), state.after(event)) } }
    }

    @Test
    fun `nothing said of a session the update has left changes anything`() {
        val late = listOf(UpdateEvent.AudioStarted(SESSION), UpdateEvent.Refused(SESSION, UpdateFailure.Unexplained))

        states.filterNot { state -> state is WithAndroid }.forEach { state -> late.forEach { event -> assertEquals("$event in $state", UpdateTurn(state), state.after(event)) } }
    }

    @Test
    fun `a tap after a failure downloads again, asking GitHub about the file only when it came damaged`() {
        ended.forEach { state ->
            val askAgain = state.failure == UpdateFailure.Damaged
            assertEquals(UpdateTurn(Downloading(release, bytes = 0), listOf(Download(release, askAgain))), state.after(UpdateEvent.Tapped(release)))
        }
    }

    @Test
    fun `an app just updated deletes the APK it came from, unless an update of its own has one`() {
        assertEquals(UpdateTurn(Idle, listOf(Delete)), Idle.after(UpdateEvent.Replaced))
        (states - Idle).forEach { state -> assertEquals(UpdateTurn(state), state.after(UpdateEvent.Replaced)) }
    }

    @Test
    fun `every state but idle says which release it is about`() {
        assertEquals(null, Idle.release)
        assertTrue((states - Idle).all { state -> state.release == release })
    }

    @Test
    fun `a step that no state began cannot end`() {
        val ends = listOf(UpdateEvent.Progressed(release, bytes = 1), UpdateEvent.Downloaded, UpdateEvent.HeldBack, UpdateEvent.Stopped(UpdateFailure.Damaged), UpdateEvent.HandedOver(SESSION))
        val ofDownload = setOf<UpdateEvent>(ends[0], ends[1], ends[3])
        val ofChecks = setOf<UpdateEvent>(ends[2], ends[3], ends[4])

        states.forEach { state ->
            val expected = when (state) {
                is Downloading -> ofDownload
                is Checking -> ofChecks
                is Idle, is Held, is WithAndroid, is Failed -> emptySet()
            }
            (ends - expected).forEach { event -> assertThrows("$event in $state", IllegalStateException::class.java) { state.after(event) } }
        }
    }
}
