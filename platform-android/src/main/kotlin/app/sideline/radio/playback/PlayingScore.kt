package app.sideline.radio.playback

import app.sideline.radio.core.CoreState
import app.sideline.radio.core.nowPlaying
import app.sideline.radio.rules.PlayingScore
import app.sideline.radio.time.EPOCH
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * SessionUpdateRate. Over the men's scoreboard topic of 2026-12-12 21:05Z to 2026-12-13 04:30Z (75 games in play,
 * research/slice-checks/scoresA/clockrate.py, measured 2026-12-13), one game's clock alone changed every 21 s at
 * the median; 74 of 8209 gaps were under 5 s and 9 under 1 s, changes arriving together. A second apart folds
 * those into one rebuild of the notification and keeps the clock's rebuilds to one a second at most.
 */
internal val CLOCK_GAP: Duration = 1.seconds

/**
 * Until cancelled, writes the score of the game playing live, as the core's selector gives it for each of these states
 * ([nowPlaying], run on [selecting]), into [session]'s metadata, where the notification, the lock screen and a car read
 * it: each change when [sessionUpdateAt] says. Collect on the main thread, which [SessionPlayer.show] needs.
 */
internal suspend fun Flow<CoreState>.showScores(session: SessionPlayer, selecting: CoroutineDispatcher = Dispatchers.Default) {
    // What the session was last given, and when.
    var shown: PlayingScore? = null
    var shownAt = EPOCH
    map { state -> nowPlaying(state).let { playing -> playing.id?.let { id -> playing.score?.let { score -> id to score } } } }
        .distinctUntilChanged()
        .flowOn(selecting)
        .collectLatest { next ->
            val now = Clock.System.now()
            delay((sessionUpdateAt(shown, shownAt, next?.second, now) - now).inWholeMilliseconds)
            shown = next?.second
            shownAt = Clock.System.now()
            session.show(next?.first, next?.second)
        }
}

/**
 * When [next] goes to the session, [shown] having gone at [shownAt]: at once, unless only its clock changed, which
 * goes [CLOCK_GAP] after the last. A score, a phase, a hold or its release always goes at once. The session's own
 * rule: the screens read the core's copy as it changes.
 */
internal fun sessionUpdateAt(shown: PlayingScore?, shownAt: Instant, next: PlayingScore?, now: Instant): Instant {
    val clockOnly = shown != null && next != null && shown.title == next.title && shown.state::class == next.state::class
    return if (clockOnly) maxOf(now, shownAt + CLOCK_GAP) else now
}
