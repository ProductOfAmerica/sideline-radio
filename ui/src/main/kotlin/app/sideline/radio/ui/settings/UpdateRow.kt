package app.sideline.radio.ui.settings

import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.rules.UpdateFailure
import app.sideline.radio.rules.UpdateState
import app.sideline.radio.rules.leadsToReleasePage
import app.sideline.radio.rules.mayPassNextTime
import app.sideline.radio.rules.words

private const val UPDATE = "Update"

private const val BYTES_IN_TENTH_OF_MB = 100_000L
private const val TENTHS = 10

/** The row of an update the app installs itself, to [release]: its words, and what can be done about it. */
internal data class UpdateRow(
    val release: NewerRelease,
    val title: String,
    val line: String,
    /** What is being done, such as how much has come. It changes all the time, so it is not read out as [title] and [line] are. */
    val step: String? = null,
    /** How much of the APK is here, from 0 to 1, while the update is under way. */
    val progress: Float? = null,
    /** The word on its button; null while there is nothing to tap. */
    val button: String? = null,
    /** Whether the release page is offered under it. */
    val releasePage: Boolean = false,
    /** Whether the listener has asked for it, whatever has come of that; until then it is only offered. */
    val asked: Boolean = true,
)

/**
 * The row for [newest], the newest release there is, with the update as [state] has it, while audio is under way or not
 * ([playing]); null when there is nothing newer, or nothing the app can install itself, which leaves the version's row to
 * tell of it. It never says that Android will not ask, for it may on any version, nor that Android is about to install it:
 * before Android 14 the listener can cancel its first question without a word to the app.
 */
internal fun updateRow(newest: NewerRelease?, state: UpdateState, playing: Boolean): UpdateRow? = when (state) {
    UpdateState.Idle -> newest?.let(::offered)
    is UpdateState.Downloading -> downloading(state, playing)
    is UpdateState.Checking -> underWay(state.release, line = closing(playing), step = "Checking the download", progress = 1f)
    is UpdateState.WithAndroid -> if (state.overdue) waiting(state.release, playing) else underWay(state.release, line = "Android has it now. The app closes to install it.", progress = 1f)
    is UpdateState.Held -> if (state.release == newest) waiting(newest, playing) else newest?.let(::offered)
    is UpdateState.Failed -> if (state.release.version == newest?.version) failed(newest, state.failure) else newest?.let(::offered)
}

/** The version whose release page the version's row opens: that of [newest], unless [update] tells of it, which alone knows whether the page may be opened. */
internal fun releaseForVersionRow(newest: NewerRelease?, update: UpdateRow?): String? = newest?.version.takeIf { update == null }

private fun offered(release: NewerRelease): UpdateRow? = release.apk?.let { apk ->
    UpdateRow(release, title = "Version ${release.version} is out", line = "Downloads ${megabytes(apk.bytes)} MB. The app closes to install it.", button = UPDATE, asked = false)
}

private fun downloading(state: UpdateState.Downloading, playing: Boolean): UpdateRow {
    // Its size is not known while GitHub is asked about it.
    val apk = state.release.apk ?: return underWay(state.release, line = closing(playing), step = "Downloading", progress = 0f)
    return underWay(state.release, line = closing(playing), step = "Downloaded ${megabytes(state.bytes)} of ${megabytes(apk.bytes)} MB", progress = state.bytes.toFloat() / apk.bytes)
}

private fun underWay(release: NewerRelease, line: String, progress: Float, step: String? = null): UpdateRow = UpdateRow(release, title = "Updating to version ${release.version}", line = line, step = step, progress = progress)

/** The row of a downloaded release that waits for a tap: audio held it back, or Android has said nothing of it, as when the listener cancelled its question. */
private fun waiting(release: NewerRelease, playing: Boolean): UpdateRow = UpdateRow(release, title = "Version ${release.version} is downloaded", line = closing(playing), button = UPDATE)

/** That installing closes the app, and what to do first while something plays. */
private fun closing(playing: Boolean): String = if (playing) "The app closes to install it, so stop listening first." else "The app closes to install it."

private fun failed(release: NewerRelease, failure: UpdateFailure): UpdateRow = UpdateRow(
    release,
    title = "Version ${release.version} was not installed",
    line = failure.words(),
    button = "Try again".takeIf { failure.mayPassNextTime() },
    releasePage = failure.leadsToReleasePage(),
)

/** [bytes] in megabytes to the nearest tenth, as "4.7". */
private fun megabytes(bytes: Long): String {
    val tenths = (bytes + BYTES_IN_TENTH_OF_MB / 2) / BYTES_IN_TENTH_OF_MB
    return "${tenths / TENTHS}.${tenths % TENTHS}"
}
