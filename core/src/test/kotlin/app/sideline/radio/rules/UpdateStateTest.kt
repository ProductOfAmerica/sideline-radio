package app.sideline.radio.rules

import app.sideline.radio.rules.UpdateState.Checking
import app.sideline.radio.rules.UpdateState.Downloading
import app.sideline.radio.rules.UpdateState.Failed
import app.sideline.radio.rules.UpdateState.Held
import app.sideline.radio.rules.UpdateState.Idle
import app.sideline.radio.rules.UpdateState.WithAndroid
import app.sideline.radio.rules.UpdateStep.Abandon
import app.sideline.radio.rules.UpdateStep.AbandonLeftovers
import app.sideline.radio.rules.UpdateStep.Delete
import app.sideline.radio.rules.UpdateStep.Download
import app.sideline.radio.rules.UpdateStep.Install
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SESSION = 41
private val SCREEN = ConfirmScreen(action = "android.content.pm.action.CONFIRM_INSTALL", packageName = "com.android.packageinstaller")

/** Every change of an update, and what is carried out for it. */
class UpdateStateTest {
    private val release = NewerRelease("0.7.0", ApkFile(bytes = 1_000, sha256 = "aa"))
    private val later = NewerRelease("0.8.0", ApkFile(bytes = 2_000, sha256 = "bb"))

    private val withAndroid = listOf(WithAndroid(release, SESSION), WithAndroid(release, SESSION, question = SCREEN), WithAndroid(release, SESSION, overdue = true))
    private val askedBack = WithAndroid(release, SESSION, askedBack = true)
    private val underWay = listOf(Downloading(release, bytes = 10), Checking(release), askedBack) + withAndroid.filterNot { state -> state.overdue }
    private val ended = UpdateFailure.entries.map { failure -> Failed(release, failure) }
    private val states = listOf(Idle, Held(release)) + underWay + withAndroid.last() + ended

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
    fun `audio that starts while Android has the APK asks for it back, and the file is held once Android lets go`() {
        withAndroid.forEach { state ->
            val asked = state.after(UpdateEvent.AudioStarted)

            assertEquals("a question of its goes unopened", UpdateTurn(askedBack.copy(overdue = state.overdue), listOf(Abandon(SESSION))), asked)
            assertEquals(UpdateTurn(Held(release), listOf(Abandon(SESSION))), asked.state.after(UpdateEvent.Declined(SESSION)))
        }
    }

    @Test
    fun `an APK asked back is Android's until it says so, opens no question, and is offered again when nothing is said`() {
        listOf(UpdateEvent.AudioStarted, UpdateEvent.Asked(SESSION, SCREEN), UpdateEvent.Tapped(release)).forEach { event -> assertEquals("$event", UpdateTurn(askedBack), askedBack.after(event)) }

        // As when it had begun to install it, and could not.
        assertEquals(UpdateTurn(Failed(release, UpdateFailure.NoRoom), listOf(Abandon(SESSION), Delete)), askedBack.after(UpdateEvent.Refused(SESSION, UpdateFailure.NoRoom)))
        assertEquals(UpdateTurn(askedBack.copy(overdue = true)), askedBack.after(UpdateEvent.Overdue(SESSION)))
    }

    @Test
    fun `audio gives up what an earlier process left with Android, but for an install that has done so`() {
        (listOf(Idle, Downloading(release, bytes = 10), Held(release)) + ended).forEach { state -> assertEquals("$state", UpdateTurn(state, listOf(AbandonLeftovers)), state.after(UpdateEvent.AudioStarted)) }
        assertEquals(UpdateTurn(Checking(release)), Checking(release).after(UpdateEvent.AudioStarted))
    }

    @Test
    fun `Android's refusal ends the update, its session and its file`() {
        UpdateFailure.entries.forEach { failure ->
            withAndroid.forEach { state ->
                assertEquals(UpdateTurn(Failed(release, failure), listOf(Abandon(SESSION), Delete)), state.after(UpdateEvent.Refused(SESSION, failure)))
            }
        }
    }

    @Test
    fun `the listener's no goes back to the offer, with no error and no file`() {
        withAndroid.forEach { state -> assertEquals(UpdateTurn(Idle, listOf(Abandon(SESSION), Delete)), state.after(UpdateEvent.Declined(SESSION))) }
    }

    @Test
    fun `Android can ask more than once, and each question waits until it is opened`() {
        val asked = WithAndroid(release, SESSION).after(UpdateEvent.Asked(SESSION, SCREEN))
        assertEquals(UpdateTurn(WithAndroid(release, SESSION, question = SCREEN)), asked)
        val opened = asked.state.after(UpdateEvent.Opened(SESSION))
        assertEquals(UpdateTurn(WithAndroid(release, SESSION)), opened)

        val second = SCREEN.copy(action = "android.content.pm.action.CONFIRM_DEVELOPER_VERIFICATION")
        assertEquals(UpdateTurn(WithAndroid(release, SESSION, question = second)), opened.state.after(UpdateEvent.Asked(SESSION, second)))
        assertEquals("after a long silence too", UpdateTurn(WithAndroid(release, SESSION, question = second)), WithAndroid(release, SESSION, overdue = true).after(UpdateEvent.Asked(SESSION, second)))
    }

    @Test
    fun `an answer is overdue only while none is waited for from the listener`() {
        assertEquals(UpdateTurn(WithAndroid(release, SESSION, overdue = true)), WithAndroid(release, SESSION).after(UpdateEvent.Overdue(SESSION)))
        assertEquals(UpdateTurn(WithAndroid(release, SESSION, question = SCREEN)), WithAndroid(release, SESSION, question = SCREEN).after(UpdateEvent.Overdue(SESSION)))
    }

    @Test
    fun `a tap once Android is overdue gives its session up and installs the same file in another`() {
        val overdue = WithAndroid(release, SESSION, overdue = true)

        assertEquals(UpdateTurn(Checking(release), listOf(Abandon(SESSION), Install(release))), overdue.after(UpdateEvent.Tapped(release)))
        assertEquals(UpdateTurn(Downloading(later, bytes = 0), listOf(Abandon(SESSION), Download(later, askAgain = false))), overdue.after(UpdateEvent.Tapped(later)))
    }

    @Test
    fun `nothing said of another session changes anything, in any state`() {
        states.forEach { state -> saidOf(SESSION + 1).forEach { event -> assertEquals("$event in $state", UpdateTurn(state), state.after(event)) } }
    }

    @Test
    fun `nothing said of a session the update has left changes anything`() {
        states.filterNot { state -> state is WithAndroid }.forEach { state -> saidOf(SESSION).forEach { event -> assertEquals("$event in $state", UpdateTurn(state), state.after(event)) } }
    }

    @Test
    fun `whatever leaves a session gives it up, and whatever ends an update deletes its file`() {
        val turns = withAndroid.flatMap { state -> (saidOf(SESSION) + UpdateEvent.Tapped(release) + UpdateEvent.Tapped(later)).map(state::after) }

        val left = turns.filterNot { turn -> turn.state is WithAndroid }
        assertTrue(left.isNotEmpty() && left.all { turn -> turn.steps.first() == Abandon(SESSION) })
        assertTrue(turns.filter { turn -> turn.state is WithAndroid }.all { turn -> turn.steps.isEmpty() })
        assertEquals(left.filter { turn -> turn.state is Idle || turn.state is Failed }, left.filter { turn -> Delete in turn.steps })
    }

    @Test
    fun `a tap after a failure downloads again, asking GitHub about the file only when it came damaged`() {
        ended.forEach { state ->
            val askAgain = state.failure == UpdateFailure.Damaged
            assertEquals(UpdateTurn(Downloading(release, bytes = 0, askAgain), listOf(Download(release, askAgain))), state.after(UpdateEvent.Tapped(release)))
        }
    }

    @Test
    fun `GitHub still has to be asked until it answers, and then no more`() {
        val asking = Downloading(release, bytes = 0, askAgain = true)

        val unanswered = asking.after(UpdateEvent.Stopped(UpdateFailure.Unreachable))
        assertEquals(UpdateTurn(Failed(release, UpdateFailure.Unreachable, askAgain = true), listOf(Delete)), unanswered)
        assertEquals(UpdateTurn(asking, listOf(Download(release, askAgain = true))), unanswered.state.after(UpdateEvent.Tapped(release)))

        val answered = asking.after(UpdateEvent.Progressed(later, bytes = 0))
        assertEquals(UpdateTurn(Downloading(later, bytes = 0)), answered)
        assertEquals(UpdateTurn(Failed(later, UpdateFailure.Unreachable), listOf(Delete)), answered.state.after(UpdateEvent.Stopped(UpdateFailure.Unreachable)))
    }

    @Test
    fun `an app just updated gives up and deletes what the one before left, unless an update of its own is there`() {
        assertEquals(UpdateTurn(Idle, listOf(AbandonLeftovers, Delete)), Idle.after(UpdateEvent.Replaced))
        (states - Idle).forEach { state -> assertEquals(UpdateTurn(state), state.after(UpdateEvent.Replaced)) }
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

    /** Everything that can be said of [session]. */
    private fun saidOf(session: Int): List<UpdateEvent.OfSession> = listOf(
        UpdateEvent.Asked(session, SCREEN),
        UpdateEvent.Opened(session),
        UpdateEvent.Overdue(session),
        UpdateEvent.Declined(session),
        UpdateEvent.Refused(session, UpdateFailure.Unexplained),
    )
}
