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
    /** How much of the APK is here, from 0 to 1, while the update is under way. */
    val progress: Float? = null,
    /** The word on its button; null while there is nothing to tap. */
    val button: String? = null,
    /** Whether the release page is offered under it. */
    val releasePage: Boolean = false,
)

/**
 * The row for [newest], the newest release there is, with the update as [state] has it, while audio is under way or not
 * ([playing]); null when there is nothing newer, or nothing the app can install itself, which leaves the version's row to
 * tell of it. It never says that Android will not ask, for it may on any version.
 */
internal fun updateRow(newest: NewerRelease?, state: UpdateState, playing: Boolean): UpdateRow? = when (state) {
    UpdateState.Idle -> newest?.let(::offered)
    is UpdateState.Downloading -> downloading(state.release, state.bytes)
    is UpdateState.Checking -> underWay(state.release, line = "Checking the download", progress = 1f)
    is UpdateState.WithAndroid -> if (state.overdue) unanswered(state.release) else underWay(state.release, line = "Android has it now, and closes the app to install it.", progress = 1f)
    is UpdateState.Held -> if (state.release == newest) held(newest, playing) else newest?.let(::offered)
    is UpdateState.Failed -> if (state.release.version == newest?.version) failed(newest, state.failure) else newest?.let(::offered)
}

/** The version whose release page the version's row opens: that of [newest], unless [update] tells of it, which alone knows whether the page may be opened. */
internal fun releaseForVersionRow(newest: NewerRelease?, update: UpdateRow?): String? = newest?.version.takeIf { update == null }

private fun offered(release: NewerRelease): UpdateRow? = release.apk?.let { apk ->
    UpdateRow(release, title = "Version ${release.version} is out", line = "Downloads ${megabytes(apk.bytes)} MB. The app closes to install it.", button = UPDATE)
}

private fun downloading(release: NewerRelease, bytes: Long): UpdateRow {
    // Its size is not known while GitHub is asked about it.
    val apk = release.apk ?: return underWay(release, line = "Downloading", progress = 0f)
    return underWay(release, line = "Downloaded ${megabytes(bytes)} of ${megabytes(apk.bytes)} MB", progress = bytes.toFloat() / apk.bytes)
}

private fun underWay(release: NewerRelease, line: String, progress: Float): UpdateRow = UpdateRow(release, title = "Updating to version ${release.version}", line = line, progress = progress)

private fun unanswered(release: NewerRelease): UpdateRow = ready(release, line = "Android has not installed it so far. The app closes when it does.")

private fun held(release: NewerRelease, playing: Boolean): UpdateRow = ready(release, line = if (playing) "The app closes to install it, so stop listening first." else "The app closes to install it.")

private fun ready(release: NewerRelease, line: String): UpdateRow = UpdateRow(release, title = "Version ${release.version} is downloaded", line = line, button = UPDATE)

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
