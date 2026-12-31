package app.sideline.radio.core

import app.sideline.radio.rules.ApkFile
import app.sideline.radio.rules.NewerRelease
import app.sideline.radio.rules.UpdateEvent
import app.sideline.radio.rules.UpdateFailure
import app.sideline.radio.rules.UpdateStep
import app.sideline.radio.rules.refusalOf
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException

/**
 * The slow work of [Updating], done through the [ports]: finding out whether a release can be taken at all, and the two long
 * steps of an update. Each step [post]s how far it is and what came of it, or throws [UpdateStopped].
 */
internal class UpdateWork(private val ports: UpdatePorts, private val releaseSigner: String, private val core: StateFlow<CoreState>, private val post: (UpdateEvent) -> Unit) {
    /** [release] without its APK, which leaves its release page, unless this copy is one Android puts it in place of, and the phone lets the app install it. */
    suspend fun offered(release: NewerRelease?): NewerRelease? {
        if (release?.apk == null) return release
        val replaceable = ports.installer.installed().signers == setOf(releaseSigner)
        return if (replaceable && !ports.installer.installsForbidden()) release else release.copy(apk = null)
    }

    suspend fun download(step: UpdateStep.Download) {
        val release = if (step.askAgain || step.release.apk == null) askAgain() else step.release
        val apk = release?.apk ?: throw UpdateStopped(UpdateFailure.Unreachable)
        // Of the release GitHub has named, before any of it comes, so that a failure is told of that one.
        post(UpdateEvent.Progressed(release, bytes = 0))
        ports.download.fetch(release.version, apk) { bytes -> post(UpdateEvent.Progressed(release, bytes)) }
        post(UpdateEvent.Downloaded)
    }

    /** Gives up what a process that did not live to end its try left with Android. Only while this process has no session of its own. */
    fun abandonLeftovers() = ports.installer.sessions().forEach(ports.installer::abandon)

    suspend fun install(release: NewerRelease) {
        abandonLeftovers()
        val session = ports.installer.open()
        var handedOver = false
        try {
            refusalOf(ports.installer.write(session), release)?.let { failure -> throw UpdateStopped(failure) }
            // Last, as audio can start at any moment, and nothing stops an install that has begun.
            if (core.value.audioUnderWay) return post(UpdateEvent.HeldBack)
            handedOver = true
            commit(session)
        } finally {
            if (!handedOver) ports.installer.abandon(session)
        }
    }

    private suspend fun askAgain(): NewerRelease? = try {
        ports.releases.askAgain()
    } catch (unanswered: IOException) {
        throw UpdateStopped(UpdateFailure.Unreachable, unanswered)
    }

    /** Why what was [written] to the session is not installed; null when it may be: it is the very file GitHub described, and a newer release of this app. */
    private suspend fun refusalOf(written: ApkFile, release: NewerRelease): UpdateFailure? = if (written == release.apk) {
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
