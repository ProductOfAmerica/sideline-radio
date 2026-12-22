package app.sideline.radio.playback

import android.os.Bundle
import androidx.media3.session.SessionCommand
import app.sideline.radio.core.SleepChoice
import kotlin.time.Duration.Companion.milliseconds

// The sleep timer as a custom command of the media session, which only this app's own controllers are offered.

internal val SET_SLEEP_TIMER = SessionCommand("app.sideline.radio.SET_SLEEP_TIMER", Bundle.EMPTY)

private const val CHOICE = "choice"
private const val AFTER = "after"
private const val LENGTH = "lengthMs"
private const val ITEM = "item"
private const val GAME = "game"

/** The command's arguments for this choice; empty for null, which switches the timer off. */
internal fun SleepChoice?.toArgs(): Bundle = Bundle().also { args ->
    when (this) {
        null -> Unit

        is SleepChoice.After -> {
            args.putString(CHOICE, AFTER)
            args.putLong(LENGTH, length.inWholeMilliseconds)
        }

        SleepChoice.EndOfItem -> args.putString(CHOICE, ITEM)

        SleepChoice.EndOfGame -> args.putString(CHOICE, GAME)
    }
}

/** The choice [args] carry ([toArgs]). */
internal fun sleepChoiceOf(args: Bundle): SleepChoice? = when (args.getString(CHOICE)) {
    AFTER -> SleepChoice.After(args.getLong(LENGTH).milliseconds)
    ITEM -> SleepChoice.EndOfItem
    GAME -> SleepChoice.EndOfGame
    else -> null
}
