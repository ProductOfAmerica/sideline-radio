package app.sideline.radio.core

import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.rules.UpdateEvent
import app.sideline.radio.rules.UpdateFailure
import app.sideline.radio.rules.UpdateStep
import app.sideline.radio.rules.refusalOf
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException

/**
 * The two long steps of an update, for [Updating], which runs one at a time: each [post]s how far it is and what came of it,
 * or throws [UpdateStopped].
 */
internal class UpdateWork(private val ports: UpdatePorts, private val core: StateFlow<CoreState>, private val post: (UpdateEvent) -> Unit) {
    suspend fun download(step: UpdateStep.Download) {
        val release = if (step.askAgain || step.release.apk == null) askAgain() else step.release
        val apk = release?.apk ?: throw UpdateStopped(UpdateFailure.Unreachable)
        ports.download.fetch(release.version, apk) { bytes -> post(UpdateEvent.Progressed(release, bytes)) }
        post(UpdateEvent.Downloaded)
    }

    suspend fun install(release: NewerRelease) {
        val written = ports.installer.write()
        var handedOver = false
        try {
            refusalOf(written, release)?.let { failure -> throw UpdateStopped(failure) }
            // Last, as audio can start at any moment, and nothing stops an install that has begun.
            if (core.value.audioUnderWay) return post(UpdateEvent.HeldBack)
            handedOver = true
            commit(written.session)
        } finally {
            if (!handedOver) ports.installer.abandon(written.session)
        }
    }

    private suspend fun askAgain(): NewerRelease? = try {
        ports.releases.askAgain()
    } catch (unanswered: IOException) {
        throw UpdateStopped(UpdateFailure.Unreachable, unanswered)
    }

    /** Why what was [written] is not installed; null when it may be: it is the very file GitHub described, and a newer release of this app. */
    private suspend fun refusalOf(written: WrittenSession, release: NewerRelease): UpdateFailure? = if (written.apk == release.apk) {
        refusalOf(archive = ports.installer.downloaded(), installed = ports.installer.installed(), version = release.version)
    } else {
        UpdateFailure.Damaged
    }

    private fun commit(session: Int) {
        // Before Android has it, so that Android's first word finds the update there.
        post(UpdateEvent.HandedOver(session))
        try {
            ports.installer.commit(session)
        } catch (stopped: UpdateStopped) {
            post(UpdateEvent.Refused(session, stopped.failure))
        }
    }
}
