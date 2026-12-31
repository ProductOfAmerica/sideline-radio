package app.sideline.radio.rules

/** How far the app's update of itself has come. */
sealed interface UpdateState {
    /** The release it updates to; null while there is no update. */
    val release: NewerRelease?

    /** No update is under way. */
    data object Idle : UpdateState {
        override val release: NewerRelease? = null
    }

    /** [bytes] of the release's APK have come. */
    data class Downloading(override val release: NewerRelease, val bytes: Long) : UpdateState

    /** The APK is here whole, and is being checked and handed to Android. */
    data class Checking(override val release: NewerRelease) : UpdateState

    /** The APK is here and passed its checks, but audio was under way as it would have been installed, which closes the app. The next tap installs it. */
    data class Held(override val release: NewerRelease) : UpdateState

    /** Android has the APK, in its install session [session]: it ends this process as it installs it, or says why it does not. */
    data class WithAndroid(override val release: NewerRelease, val session: Int) : UpdateState

    /** It stopped because of [failure], and nothing was installed. */
    data class Failed(override val release: NewerRelease, val failure: UpdateFailure) : UpdateState
}

/** What changes an [UpdateState]. */
sealed interface UpdateEvent {
    /** The listener asked for [release], on one of the app's screens. */
    data class Tapped(val release: NewerRelease) : UpdateEvent

    /** [bytes] of the APK of [release] have come: the release asked for, or what GitHub said of it when asked again. */
    data class Progressed(val release: NewerRelease, val bytes: Long) : UpdateEvent

    /** The APK is here, as long as GitHub says and with the digest it gives. */
    data object Downloaded : UpdateEvent

    /** Audio was under way right before the APK would have been installed. */
    data object HeldBack : UpdateEvent

    /** The download or the checks ended because of [failure]. */
    data class Stopped(val failure: UpdateFailure) : UpdateEvent

    /** The APK passed its checks and is in [session], which is committed next. */
    data class HandedOver(val session: Int) : UpdateEvent

    /** Another build of the app was here until now. */
    data object Replaced : UpdateEvent

    /** Something about [session] after it was handed over, which changes nothing unless the update is still in that session. */
    sealed interface OfSession : UpdateEvent {
        val session: Int
    }

    /** Audio got under way while Android had the APK. */
    data class AudioStarted(override val session: Int) : OfSession

    /** Android did not install it, because of [failure]. */
    data class Refused(override val session: Int, val failure: UpdateFailure) : OfSession
}

/** What [app.sideline.radio.core.Updating] carries out for a turn, in order. */
sealed interface UpdateStep {
    /** Download the APK of [release], and first ask GitHub about it when [askAgain], or when nothing is known of its APK. */
    data class Download(val release: NewerRelease, val askAgain: Boolean) : UpdateStep

    /** Check the downloaded APK of [release] and have Android install it, unless audio is under way. */
    data class Install(val release: NewerRelease) : UpdateStep

    /** Give up the install session [session], if Android still has it. */
    data class Abandon(val session: Int) : UpdateStep

    /** Delete the downloaded APK. */
    data object Delete : UpdateStep
}

/** The state an event leaves, and what is carried out for it. */
data class UpdateTurn(val state: UpdateState, val steps: List<UpdateStep> = emptyList())

/**
 * [event] applied to this state. Whatever ends an update deletes its APK, and whatever leaves an install session gives it
 * up, whether or not Android has done with it.
 */
fun UpdateState.after(event: UpdateEvent): UpdateTurn = when (this) {
    UpdateState.Idle -> whileIdle(event)
    is UpdateState.Downloading -> whileDownloading(event)
    is UpdateState.Checking -> whileChecking(event)
    is UpdateState.Held -> whileHeld(event)
    is UpdateState.WithAndroid -> whileWithAndroid(event)
    is UpdateState.Failed -> whileFailed(event)
}

private fun UpdateState.whileIdle(event: UpdateEvent): UpdateTurn = when (event) {
    is UpdateEvent.Tapped -> downloading(event.release)

    // The APK this build came from.
    UpdateEvent.Replaced -> UpdateTurn(this, listOf(UpdateStep.Delete))

    is UpdateEvent.OfSession -> UpdateTurn(this)

    is UpdateEvent.Progressed, UpdateEvent.Downloaded, UpdateEvent.HeldBack, is UpdateEvent.Stopped, is UpdateEvent.HandedOver -> invalidTransition(this, event)
}

private fun UpdateState.Downloading.whileDownloading(event: UpdateEvent): UpdateTurn = when (event) {
    is UpdateEvent.Progressed -> UpdateTurn(UpdateState.Downloading(event.release, event.bytes))

    UpdateEvent.Downloaded -> checking(release)

    is UpdateEvent.Stopped -> failed(release, event.failure)

    // A second tap while one runs.
    is UpdateEvent.Tapped, UpdateEvent.Replaced, is UpdateEvent.OfSession -> UpdateTurn(this)

    UpdateEvent.HeldBack, is UpdateEvent.HandedOver -> invalidTransition(this, event)
}

private fun UpdateState.Checking.whileChecking(event: UpdateEvent): UpdateTurn = when (event) {
    UpdateEvent.HeldBack -> UpdateTurn(UpdateState.Held(release))
    is UpdateEvent.HandedOver -> UpdateTurn(UpdateState.WithAndroid(release, event.session))
    is UpdateEvent.Stopped -> failed(release, event.failure)
    is UpdateEvent.Tapped, UpdateEvent.Replaced, is UpdateEvent.OfSession -> UpdateTurn(this)
    is UpdateEvent.Progressed, UpdateEvent.Downloaded -> invalidTransition(this, event)
}

private fun UpdateState.Held.whileHeld(event: UpdateEvent): UpdateTurn = when (event) {
    // A newer release may have come out while this one waited.
    is UpdateEvent.Tapped -> if (event.release == release) checking(release) else downloading(event.release)

    UpdateEvent.Replaced, is UpdateEvent.OfSession -> UpdateTurn(this)

    is UpdateEvent.Progressed, UpdateEvent.Downloaded, UpdateEvent.HeldBack, is UpdateEvent.Stopped, is UpdateEvent.HandedOver -> invalidTransition(this, event)
}

private fun UpdateState.WithAndroid.whileWithAndroid(event: UpdateEvent): UpdateTurn = when (event) {
    is UpdateEvent.OfSession -> if (event.session == session) leaving(event) else UpdateTurn(this)
    is UpdateEvent.Tapped, UpdateEvent.Replaced -> UpdateTurn(this)
    is UpdateEvent.Progressed, UpdateEvent.Downloaded, UpdateEvent.HeldBack, is UpdateEvent.Stopped, is UpdateEvent.HandedOver -> invalidTransition(this, event)
}

private fun UpdateState.WithAndroid.leaving(event: UpdateEvent.OfSession): UpdateTurn {
    val next = when (event) {
        is UpdateEvent.AudioStarted -> UpdateTurn(UpdateState.Held(release))
        is UpdateEvent.Refused -> failed(release, event.failure)
    }
    return next.copy(steps = listOf(UpdateStep.Abandon(session)) + next.steps)
}

private fun UpdateState.Failed.whileFailed(event: UpdateEvent): UpdateTurn = when (event) {
    // Another file may have taken the damaged one's place on GitHub since.
    is UpdateEvent.Tapped -> downloading(event.release, askAgain = failure == UpdateFailure.Damaged)

    UpdateEvent.Replaced, is UpdateEvent.OfSession -> UpdateTurn(this)

    is UpdateEvent.Progressed, UpdateEvent.Downloaded, UpdateEvent.HeldBack, is UpdateEvent.Stopped, is UpdateEvent.HandedOver -> invalidTransition(this, event)
}

private fun downloading(release: NewerRelease, askAgain: Boolean = false): UpdateTurn = UpdateTurn(UpdateState.Downloading(release, bytes = 0), listOf(UpdateStep.Download(release, askAgain)))

private fun checking(release: NewerRelease): UpdateTurn = UpdateTurn(UpdateState.Checking(release), listOf(UpdateStep.Install(release)))

private fun failed(release: NewerRelease, failure: UpdateFailure): UpdateTurn = UpdateTurn(UpdateState.Failed(release, failure), listOf(UpdateStep.Delete))
