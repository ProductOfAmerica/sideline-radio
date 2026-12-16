package app.sideline.radio.reminders

/**
 * Where asking for notifications stands when the listener switches reminders on. Kept with the
 * settings screen's saved state, as Android's answer can reach an activity made again.
 */
internal enum class NotificationAsking {
    /** No request is out. */
    Idle,

    /** A request is out, and a refusal will be the listener's own answer. */
    Answerable,

    /**
     * A request is out that Android may refuse without showing its dialog, as it does once the
     * dialog was refused twice. It does not say which it did (developer.android.com/training/
     * permissions/requesting, "Handle permission denial"), so the answer tells them apart.
     */
    MaybeUnseen,
}

/** How Android answered a request. */
internal enum class PermissionAnswer {
    Granted,
    Refused,

    /** No answer: another request was out, and Android allows one at a time. */
    Cancelled,
}

internal sealed interface AskingEvent {
    /**
     * The listener switched reminders on. [refusedOnce] is Android's word that a reason may be
     * given, which it says after one refusal and no longer after two.
     */
    data class SwitchedOn(val shown: Boolean, val permissionMissing: Boolean, val askedBefore: Boolean, val refusedOnce: Boolean) : AskingEvent

    /** Android answered the request. [refusedOnce] is read after the answer. */
    data class Answered(val answer: PermissionAnswer, val refusedOnce: Boolean) : AskingEvent
}

/** What to do as [NotificationAsking] changes. */
internal enum class AskingStep {
    Nothing,

    /** Android's dialog. */
    Ask,

    /** The app's notification settings, where notifications refused for good, or switched off there, can be switched on. */
    OpenSettings,
}

internal data class AskingTurn(val asking: NotificationAsking, val step: AskingStep)

/** The one place [NotificationAsking] changes. */
internal fun NotificationAsking.after(event: AskingEvent): AskingTurn = when (this) {
    NotificationAsking.Idle -> when (event) {
        is AskingEvent.SwitchedOn -> firstAsk(event)
        is AskingEvent.Answered -> error("$event in $this: no request was out")
    }

    // The dialog on its way or up answers this too.
    NotificationAsking.Answerable -> when (event) {
        is AskingEvent.SwitchedOn -> AskingTurn(this, AskingStep.Nothing)

        // A refusal the listener made is left alone.
        is AskingEvent.Answered -> AskingTurn(NotificationAsking.Idle, AskingStep.Nothing)
    }

    NotificationAsking.MaybeUnseen -> when (event) {
        is AskingEvent.SwitchedOn -> AskingTurn(this, AskingStep.Nothing)
        is AskingEvent.Answered -> maybeUnseenAnswered(event)
    }
}

/** Reminders switched on with no request out. */
private fun firstAsk(event: AskingEvent.SwitchedOn): AskingTurn = when {
    event.shown -> AskingTurn(NotificationAsking.Idle, AskingStep.Nothing)

    // Never asked, or refused once: the dialog shows. Otherwise it was refused twice, or
    // perhaps only dismissed, which may leave no trace and still show it.
    event.permissionMissing && (!event.askedBefore || event.refusedOnce) -> AskingTurn(NotificationAsking.Answerable, AskingStep.Ask)

    event.permissionMissing -> AskingTurn(NotificationAsking.MaybeUnseen, AskingStep.Ask)

    // Granted, yet off: the app's notifications or its reminders channel are off in Android's settings.
    else -> AskingTurn(NotificationAsking.Idle, AskingStep.OpenSettings)
}

/** Android's answer to a request it may have refused without showing its dialog. */
private fun maybeUnseenAnswered(event: AskingEvent.Answered): AskingTurn = when (event.answer) {
    PermissionAnswer.Granted, PermissionAnswer.Cancelled -> AskingTurn(NotificationAsking.Idle, AskingStep.Nothing)

    // Still no reason to give: Android refused without the dialog, or it was dismissed
    // again. A refusal in the dialog would have left one.
    PermissionAnswer.Refused -> AskingTurn(NotificationAsking.Idle, if (event.refusedOnce) AskingStep.Nothing else AskingStep.OpenSettings)
}
