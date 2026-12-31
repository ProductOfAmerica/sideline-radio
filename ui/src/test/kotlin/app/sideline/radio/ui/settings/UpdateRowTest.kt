package app.sideline.radio.ui.settings

import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.ConfirmScreen
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.rules.UpdateFailure
import app.sideline.radio.rules.UpdateState
import app.sideline.radio.rules.words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SESSION = 41

/** What the update's row says and offers in each state. */
class UpdateRowTest {
    private val release = NewerRelease("0.7.0", ApkFile(bytes = 4_733_514, sha256 = "aa"))
    private val later = NewerRelease("0.8.0", ApkFile(bytes = 5_000_000, sha256 = "bb"))

    @Test
    fun `before the tap it says how much is downloaded and that the app closes`() {
        assertEquals(UpdateRow(release, title = "Version 0.7.0 is out", line = "Downloads 4.7 MB. The app closes to install it.", button = "Update", asked = false), row(UpdateState.Idle))
    }

    @Test
    fun `it counts as asked for from the tap on, whatever comes of it, and a later release as offered`() {
        val states = listOf(UpdateState.Downloading(release, bytes = 0), UpdateState.Checking(release), UpdateState.Held(release), UpdateState.WithAndroid(release, SESSION), UpdateState.WithAndroid(release, SESSION, overdue = true), UpdateState.Failed(release, UpdateFailure.Unreachable))

        states.forEach { state -> assertTrue("$state", row(state).asked) }
        assertEquals(false, updateRow(later, UpdateState.Failed(release, UpdateFailure.Unreachable), playing = false)?.asked)
    }

    @Test
    fun `with nothing newer, or nothing the app can install itself, there is no row`() {
        assertNull(updateRow(newest = null, UpdateState.Idle, playing = false))
        assertNull(updateRow(release.copy(apk = null), UpdateState.Idle, playing = false))
    }

    @Test
    fun `under way it says that the app closes, which the notice that can begin it does not`() {
        val downloading = listOf(0L, 2_100_000L, 4_733_514L).map { bytes -> row(UpdateState.Downloading(release, bytes)) }

        assertEquals("read out once, however much has come", setOf("Updating to version 0.7.0" to "The app closes to install it."), downloading.map { row -> row.title to row.line }.toSet())
        assertEquals(listOf("Downloaded 0.0 of 4.7 MB", "Downloaded 2.1 of 4.7 MB", "Downloaded 4.7 of 4.7 MB"), downloading.map(UpdateRow::step))
        assertEquals("The app closes to install it.", row(UpdateState.Checking(release)).line)
        assertEquals("while something plays it will not", "The app closes to install it, so stop listening first.", updateRow(release, UpdateState.Downloading(release, bytes = 1), playing = true)?.line)
    }

    @Test
    fun `under way it says how far it is, and offers no second tap`() {
        val half = row(UpdateState.Downloading(release, bytes = 2_100_000))
        assertEquals("Updating to version 0.7.0" to "Downloaded 2.1 of 4.7 MB", half.title to half.step)
        assertEquals(0.444f, checkNotNull(half.progress), 0.001f)

        val steps = listOf(half, row(UpdateState.Checking(release)), row(UpdateState.WithAndroid(release, SESSION)), row(UpdateState.WithAndroid(release, SESSION, question = ConfirmScreen(action = "a", packageName = "b"))))
        steps.forEach { step -> assertNull(step.button) }
        assertEquals(listOf(1f, 1f, 1f), steps.drop(1).map(UpdateRow::progress))
    }

    @Test
    fun `a download of a size not known yet says so with no number`() {
        assertEquals("Downloading", row(UpdateState.Downloading(release.copy(apk = null), bytes = 0)).step)
    }

    @Test
    fun `an update that audio holds back asks to stop listening, and for a tap once nothing plays`() {
        val playing = checkNotNull(updateRow(release, UpdateState.Held(release), playing = true))
        val quiet = checkNotNull(updateRow(release, UpdateState.Held(release), playing = false))

        assertEquals("Version 0.7.0 is downloaded" to "The app closes to install it, so stop listening first.", playing.title to playing.line)
        assertEquals("The app closes to install it.", quiet.line)
        assertEquals(listOf("Update", "Update"), listOf(playing.button, quiet.button))
    }

    @Test
    fun `an update Android says nothing of is offered again, as one held is, for the listener may have cancelled it`() {
        listOf(false, true).forEach { playing ->
            assertEquals(updateRow(release, UpdateState.Held(release), playing), updateRow(release, UpdateState.WithAndroid(release, SESSION, overdue = true), playing))
        }
        assertEquals("nor is it told before that an install is sure", "Android has it now. The app closes to install it.", row(UpdateState.WithAndroid(release, SESSION)).line)
    }

    @Test
    fun `a failure says what happened, and offers another try and the release page only where they can help`() {
        val rows = UpdateFailure.entries.associateWith { failure -> row(UpdateState.Failed(release, failure)) }

        rows.forEach { (failure, row) ->
            assertEquals("Version 0.7.0 was not installed", row.title)
            assertEquals(failure.words(), row.line)
        }
        assertEquals(
            setOf(UpdateFailure.Unreachable, UpdateFailure.Damaged, UpdateFailure.NoRoom, UpdateFailure.Blocked, UpdateFailure.Unexplained),
            rows.filterValues { row -> row.button == "Try again" }.keys,
        )
        assertEquals(setOf(UpdateFailure.Unreachable, UpdateFailure.Damaged, UpdateFailure.Unexplained), rows.filterValues(UpdateRow::releasePage).keys)
        assertTrue("where nothing helps, it says so", listOf("There is nothing to do until the next version.", "It cannot be installed on this phone.").all { words -> rows.values.any { row -> words in row.line } })
        assertEquals(2, rows.values.count { row -> row.line.endsWith("Trying again will not help.") })
    }

    @Test
    fun `a later release takes the place of one held or failed, but not of one under way`() {
        listOf(UpdateState.Held(release), UpdateState.Failed(release, UpdateFailure.NotVerified)).forEach { state ->
            assertEquals("$state", "Version 0.8.0 is out", updateRow(later, state, playing = false)?.title)
        }
        assertEquals("Updating to version 0.7.0", updateRow(later, UpdateState.Checking(release), playing = false)?.title)
    }

    @Test
    fun `a failure stays told when GitHub no longer has the APK`() {
        val row = updateRow(release.copy(apk = null), UpdateState.Failed(release.copy(apk = null), UpdateFailure.Unreachable), playing = false)

        assertNotNull(row)
        assertTrue(row?.releasePage == true)
    }

    @Test
    fun `the version's row opens the release page only where no row of the update's own is`() {
        val pageOnly = release.copy(apk = null)
        assertEquals("0.7.0", releaseForVersionRow(pageOnly, updateRow(pageOnly, UpdateState.Idle, playing = false)))
        assertNull(releaseForVersionRow(release, row(UpdateState.Idle)))

        // Refused, and GitHub's next answer names no APK the app can go by.
        assertNull(releaseForVersionRow(pageOnly, updateRow(pageOnly, UpdateState.Failed(release, UpdateFailure.NotVerified), playing = false)))
    }

    @Test
    fun `nothing promises that Android will not ask`() {
        val states = listOf(UpdateState.Idle, UpdateState.Downloading(release, bytes = 1), UpdateState.Checking(release), UpdateState.Held(release), UpdateState.WithAndroid(release, SESSION), UpdateState.WithAndroid(release, SESSION, overdue = true)) +
            UpdateFailure.entries.map { failure -> UpdateState.Failed(release, failure) }

        states.map(::row).flatMap { row -> listOfNotNull(row.title, row.line, row.step) }.forEach { words -> assertFalse(words, listOf("question", "ask", "silent", "by itself").any { promise -> promise in words }) }
    }

    private fun row(state: UpdateState): UpdateRow = checkNotNull(updateRow(release, state, playing = false))
}
