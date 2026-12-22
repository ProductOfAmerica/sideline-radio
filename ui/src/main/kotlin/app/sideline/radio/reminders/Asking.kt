package app.sideline.radio.reminders

/** What something that wants notifications does next. Nothing here opens Android's settings: only a tap on Allow does. */
internal enum class AskingStep {
    Nothing,

    /** Goes on: they can be seen. */
    GoOn,

    /** Android's dialog. */
    Ask,

    /** Says notifications are off, with an Allow that opens the app's notification settings. */
    SayOff,
}

/** The step for a tap, [shown] being whether the notifications can be seen and [permissionMissing] whether Android has yet to grant them. */
internal fun askingTapped(shown: Boolean, permissionMissing: Boolean): AskingStep = when {
    shown -> AskingStep.GoOn

    // Android refuses without showing its dialog once it was refused twice; the answer then says they are off.
    permissionMissing -> AskingStep.Ask

    // Granted, yet off: the app's notifications or this channel are off in Android's settings.
    else -> AskingStep.SayOff
}

/**
 * The step for Android's answer to the request. [granted] is null for no answer: Android allows one request at a time,
 * and takes its dialog down when something else opens the app.
 */
internal fun askingAnswered(granted: Boolean?, shown: Boolean): AskingStep = when {
    granted == null -> AskingStep.Nothing
    shown -> AskingStep.GoOn
    else -> AskingStep.SayOff
}

/**
 * Whether what Android's settings page was opened for ([awaited]) goes on as the app comes back: notifications can be
 * [shown] by now, and the screen still shows the same thing ([onScreen]).
 */
internal fun goesOnAfterSettings(awaited: String?, onScreen: String?, shown: Boolean): Boolean = shown && awaited != null && awaited == onScreen
