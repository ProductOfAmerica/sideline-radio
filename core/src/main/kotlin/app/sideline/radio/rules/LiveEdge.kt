package app.sideline.radio.rules

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

// Segments are mostly 2 to 6 s (Apple recommends 6). A 6 s segment's jump plus the load after a
// jump stays under 10 s, and the 7 s between the two values is wider than that jump. One 15 s
// skip back still counts as behind. The playing game's hold behind a radio stream uses it too (Listening).
val BEHIND: Duration = 10.seconds

/**
 * Where a live broadcast plays against its live window's edge. Read on every player event,
 * which for live HLS includes each reload that changes its playlist, paused or not.
 */
enum class LiveEdge {
    /** No live window with a known length: a replay, a podcast, a radio stream, a stream still connecting. */
    Unknown,
    AtEdge,

    /** After a pause, a skip back or a long stall. PlayerConnection.goToLive returns to the edge. */
    Behind,
}
