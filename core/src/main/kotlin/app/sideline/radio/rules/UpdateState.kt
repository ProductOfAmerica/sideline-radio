package app.sideline.radio.rules

/** How far the app's update of itself has come. */
sealed interface UpdateState {
    /** The release it updates to; null while there is no update. */
    val release: NewerRelease?

    /** No update is under way. */
    data object Idle : UpdateState {
        override val release: NewerRelease? = null
    }

    /** [bytes] of the release's APK have come. [askAgain] until GitHub, asked about it again, has answered. */
    data class Downloading(override val release: NewerRelease, val bytes: Long, val askAgain: Boolean = false) : UpdateState

    /** The APK is here whole, and is being checked and handed to Android. */
    data class Checking(override val release: NewerRelease) : UpdateState

    /** The APK is here and passed its checks, but audio was under way as it would have been installed, which closes the app. The next tap installs it. */
    data class Held(override val release: NewerRelease) : UpdateState

    /**
     * Android has the APK, in its install session [session]: it ends this process as it installs it, or says why it does not.
     * It may first have the listener confirm, more than once: [question] is that screen until it is opened. [overdue] once it
     * has said nothing for a while with the app on screen, as it never does after some ways of leaving its screen.
     */
    data class WithAndroid(override val release: NewerRelease, val session: Int, val question: ConfirmScreen? = null, val overdue: Boolean = false) : UpdateState

    /**
     * It stopped because of [failure], and nothing was installed. [askAgain] when the next try first asks GitHub about the
     * APK: another file may have taken the place there of one that came damaged.
     */
    data class Failed(override val release: NewerRelease, val failure: UpdateFailure, val askAgain: Boolean = failure == UpdateFailure.Damaged) : UpdateState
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

    /** Android has the listener confirm on [screen]. */
    data class Asked(override val session: Int, val screen: ConfirmScreen) : OfSession

    /** Android's screen is opened over the app. */
    data class Opened(override val session: Int) : OfSession

    /** The app has been on screen for a while, and Android has said nothing. */
    data class Overdue(override val session: Int) : OfSession

    /** Audio got under way while Android had the APK. */
    data class AudioStarted(override val session: Int) : OfSession

    /** The listener said no. */
    data class Declined(override val session: Int) : OfSession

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
fun UpdateState.after(event: UpdateEvent): UpdateTurn {
    // Said of a session the update was never in, or has left.
    if (event is UpdateEvent.OfSession && event.session != (this as? UpdateState.WithAndroid)?.session) return UpdateTurn(this)
    return when (this) {
        UpdateState.Idle -> whileIdle(event)
        is UpdateState.Downloading -> whileDownloading(event)
        is UpdateState.Checking -> whileChecking(event)
        is UpdateState.Held -> whileHeld(event)
        is UpdateState.WithAndroid -> whileWithAndroid(event)
        is UpdateState.Failed -> whileFailed(event)
    }
}

private fun UpdateState.whileIdle(event: UpdateEvent): UpdateTurn = when (event) {
    is UpdateEvent.Tapped -> downloading(event.release)

    // The APK this build came from.
    UpdateEvent.Replaced -> UpdateTurn(this, listOf(UpdateStep.Delete))

    is UpdateEvent.Progressed, UpdateEvent.Downloaded, UpdateEvent.HeldBack, is UpdateEvent.Stopped, is UpdateEvent.HandedOver, is UpdateEvent.OfSession -> invalidTransition(this, event)
}

private fun UpdateState.Downloading.whileDownloading(event: UpdateEvent): UpdateTurn = when (event) {
    is UpdateEvent.Progressed -> UpdateTurn(UpdateState.Downloading(event.release, event.bytes))

    UpdateEvent.Downloaded -> checking(release)

    is UpdateEvent.Stopped -> failed(release, event.failure, unanswered = askAgain)

    // A second tap while one runs.
    is UpdateEvent.Tapped, UpdateEvent.Replaced -> UpdateTurn(this)

    UpdateEvent.HeldBack, is UpdateEvent.HandedOver, is UpdateEvent.OfSession -> invalidTransition(this, event)
}

private fun UpdateState.Checking.whileChecking(event: UpdateEvent): UpdateTurn = when (event) {
    UpdateEvent.HeldBack -> UpdateTurn(UpdateState.Held(release))
    is UpdateEvent.HandedOver -> UpdateTurn(UpdateState.WithAndroid(release, event.session))
    is UpdateEvent.Stopped -> failed(release, event.failure)
    is UpdateEvent.Tapped, UpdateEvent.Replaced -> UpdateTurn(this)
    is UpdateEvent.Progressed, UpdateEvent.Downloaded, is UpdateEvent.OfSession -> invalidTransition(this, event)
}

private fun UpdateState.Held.whileHeld(event: UpdateEvent): UpdateTurn = when (event) {
    is UpdateEvent.Tapped -> asked(event.release, held = release)
    UpdateEvent.Replaced -> UpdateTurn(this)
    is UpdateEvent.Progressed, UpdateEvent.Downloaded, UpdateEvent.HeldBack, is UpdateEvent.Stopped, is UpdateEvent.HandedOver, is UpdateEvent.OfSession -> invalidTransition(this, event)
}

private fun UpdateState.WithAndroid.whileWithAndroid(event: UpdateEvent): UpdateTurn {
    val next = when (event) {
        is UpdateEvent.Asked -> UpdateTurn(copy(question = event.screen, overdue = false))

        is UpdateEvent.Opened -> UpdateTurn(copy(question = null))

        is UpdateEvent.Overdue -> UpdateTurn(copy(overdue = question == null))

        is UpdateEvent.AudioStarted -> UpdateTurn(UpdateState.Held(release))

        is UpdateEvent.Declined -> UpdateTurn(UpdateState.Idle, listOf(UpdateStep.Delete))

        is UpdateEvent.Refused -> failed(release, event.failure)

        // Until Android is overdue it may be installing.
        is UpdateEvent.Tapped -> if (overdue) asked(event.release, held = release) else UpdateTurn(this)

        UpdateEvent.Replaced -> UpdateTurn(this)

        is UpdateEvent.Progressed, UpdateEvent.Downloaded, UpdateEvent.HeldBack, is UpdateEvent.Stopped, is UpdateEvent.HandedOver -> invalidTransition(this, event)
    }
    return if (next.state is UpdateState.WithAndroid) next else next.copy(steps = listOf(UpdateStep.Abandon(session)) + next.steps)
}

private fun UpdateState.Failed.whileFailed(event: UpdateEvent): UpdateTurn = when (event) {
    is UpdateEvent.Tapped -> downloading(event.release, askAgain)
    UpdateEvent.Replaced -> UpdateTurn(this)
    is UpdateEvent.Progressed, UpdateEvent.Downloaded, UpdateEvent.HeldBack, is UpdateEvent.Stopped, is UpdateEvent.HandedOver, is UpdateEvent.OfSession -> invalidTransition(this, event)
}

/** The turn of a tap for [release] with the APK of [held] here: that is installed, unless a newer release has come out since. */
private fun asked(release: NewerRelease, held: NewerRelease): UpdateTurn = if (release == held) checking(held) else downloading(release)

private fun downloading(release: NewerRelease, askAgain: Boolean = false): UpdateTurn = UpdateTurn(UpdateState.Downloading(release, bytes = 0, askAgain), listOf(UpdateStep.Download(release, askAgain)))

private fun checking(release: NewerRelease): UpdateTurn = UpdateTurn(UpdateState.Checking(release), listOf(UpdateStep.Install(release)))

/** The turn of a [failure]. [unanswered] when GitHub was to be asked about the APK and has not answered, so that it still has to be. */
private fun failed(release: NewerRelease, failure: UpdateFailure, unanswered: Boolean = false): UpdateTurn {
    val failed = UpdateState.Failed(release, failure)
    return UpdateTurn(if (unanswered) failed.copy(askAgain = true) else failed, listOf(UpdateStep.Delete))
}
