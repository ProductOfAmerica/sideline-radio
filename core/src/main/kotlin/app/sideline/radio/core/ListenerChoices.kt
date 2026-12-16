package app.sideline.radio.core

/** The listener's choices, as their stores on this device last gave them; each null until its store is read. */
data class ListenerChoices(
    /** Every entry of each school the listener starred, as the stars' store counts them. */
    val stars: Set<String>? = null,
    val switches: Switches? = null,
)

/** The listener's switches. */
data class Switches(
    /** Whether scores are shown. */
    val scores: Boolean,
    /** Whether a notification goes out before a starred team's broadcast. */
    val tipOffReminders: Boolean,
)

/**
 * The teams the reminders are for: the stars, sorted so that the same stars make the same request, which the HTTP
 * cache can answer; none while the reminders are switched off, or until both stores are read.
 */
val ListenerChoices.remindedTeams: List<String>
    get() = if (switches?.tipOffReminders == true) stars.orEmpty().sorted() else emptyList()
