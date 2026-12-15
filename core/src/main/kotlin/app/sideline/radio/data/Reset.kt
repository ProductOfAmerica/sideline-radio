package app.sideline.radio.data

/** Whether one of the listener's documents was emptied because its file could not be read, and the listener not yet told. */
enum class Reset {
    None,

    /** Emptied, and the listener has not dismissed the notice yet. */
    Unacknowledged,
}

enum class ResetEvent {
    /** The file could not be read and was replaced by an empty one. */
    Emptied,

    /** The listener dismissed the notice. */
    Acknowledged,
}

/** The only place [Reset] changes. */
fun Reset.after(event: ResetEvent): Reset = when (this) {
    Reset.None -> when (event) {
        ResetEvent.Emptied -> Reset.Unacknowledged

        // A second tap on the notice, saved after the first.
        ResetEvent.Acknowledged -> Reset.None
    }

    Reset.Unacknowledged -> when (event) {
        ResetEvent.Acknowledged -> Reset.None

        // The emptied store is a new one: what the unreadable file said is gone.
        ResetEvent.Emptied -> invalid(this, event)
    }
}

private fun invalid(state: Reset, event: ResetEvent): Nothing = error("Saved store: $event cannot happen while $state")
