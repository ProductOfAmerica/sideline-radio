package app.sideline.radio.playback

import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Decides what to do each time a load fails or the stream drops.
 *
 * Owner's rule: keep trying for ten minutes, then stop and leave a retry button. Past the
 * broadcast's scheduled end, which is only the API's guess, keep trying for two. The minutes
 * count time the listener is without audio: failures that heal while audio keeps playing never
 * add up to giving up.
 *
 * Owner's decision, 2026-12-05: a live broadcast that has given no audio since the listener
 * picked it, and whose server answers that nothing is there, has not started. That is said
 * after ten seconds instead of ten minutes.
 *
 * Times are marks on a clock that never jumps (elapsed real time, [ElapsedRealtime]), so a
 * correction of the wall clock cannot stretch or cut the window. Holds no Android types, so the
 * rules can be tested on the JVM. Called from the playback thread and the main thread, hence the locking.
 */
class ReconnectTracker {

    private var state = State(Outage.None, Listener.Paused, Item.NotLive(pick = null))

    sealed interface Decision {
        data class Retry(val delay: Duration) : Decision
        data object GiveUp : Decision

        /** Give up, and say the broadcast is not on air yet rather than that it failed. */
        data object NotOnAir : Decision
    }

    /** How a load failed. */
    sealed interface Failure {
        /** Nothing answered: no network, no DNS answer, or a timeout. Only a server that answers needs to be gone easy on. */
        data object Unreachable : Failure

        /** The server at the item's own address answered with this HTTP status. */
        data class HttpStatus(val code: Int) : Failure

        /**
         * Anything else: the far end closed the stream, sent something that could not be read, or
         * answered an error for a playlist or segment the item's address led to.
         */
        data object Other : Failure
    }

    /** What the listener picked. Equal values are the same broadcast, whatever connection plays it. */
    data class Pick(val mediaId: String, val uri: String?, val live: Boolean)

    /** What the listener is getting, as the service sees it. */
    enum class Listening {
        /** Audio is coming out. */
        Playing,

        /** Audio is wanted but none is coming: buffering, between attempts, or held back by a phone call. */
        Waiting,

        /** The listener is not asking for audio. */
        Paused,
    }

    @Synchronized
    fun onListeningChanged(listening: Listening, now: ComparableTimeMark) {
        state = next(state, Event.ListeningChanged(listening, now))
    }

    /**
     * The player was given [pick], or nothing. A different pick starts afresh: what failed
     * before was the old item's. The same one again, as each fresh connection to a radio stream
     * sets it, changes nothing.
     */
    @Synchronized
    fun onItemSet(pick: Pick?) {
        state = next(state, Event.ItemSet(pick))
    }

    /**
     * A load failed, or the stream ended early.
     *
     * @param now the moment of the failure, on the elapsed-real-time clock
     * @param endsIn time left until the broadcast's scheduled end, when the API gave one
     * @param failure what went wrong
     */
    @Synchronized
    fun onDropped(now: ComparableTimeMark, endsIn: Duration?, failure: Failure): Decision {
        val (after, decision) = Answers.drop(state, now, endsIn, failure)
        state = after
        return decision
    }

    /**
     * A retry already granted by [onDropped] starts its [delay] wait only now, later than it
     * was judged at. Judges it again without counting another attempt.
     */
    @Synchronized
    fun onWaitStarted(now: ComparableTimeMark, endsIn: Duration?, delay: Duration): Decision {
        val (after, decision) = Answers.waitStarted(state, now, endsIn, delay)
        state = after
        return decision
    }

    /** The listener pressed play or pause, or picked something else: what follows is a new outage. */
    @Synchronized
    fun reset() {
        state = next(state, Event.Reset)
    }

    private data class State(val outage: Outage, val listener: Listener, val item: Item)

    private sealed interface Outage {
        data object None : Outage

        /**
         * Failing. [since] is where the silence, and so the limit, counts from, [attempts]
         * the retries already granted, [lastFailure] when the latest failure came in.
         */
        sealed interface Failing : Outage {
            val since: ComparableTimeMark
            val attempts: Int
            val lastFailure: ComparableTimeMark
        }

        data class Open(override val since: ComparableTimeMark, override val attempts: Int, override val lastFailure: ComparableTimeMark) : Failing

        /**
         * Failing, and the server of a live broadcast with no audio yet has answered that nothing
         * is there, first at [refusedSince]. That answer starts the short try before [NotOnAir]:
         * [attempts] count from it, so the try is a few attempts whatever failed before. Audio
         * shorter than [STABLE] does not end it, but once the item has played, its failures
         * are drops.
         */
        data class Refused(
            override val since: ComparableTimeMark,
            override val attempts: Int,
            override val lastFailure: ComparableTimeMark,
            val refusedSince: ComparableTimeMark,
        ) : Failing

        /** Out of time. Every further failure gets the same answer until the listener acts. */
        data object GaveUp : Outage

        /** The broadcast has not started. Every further failure gets the same answer until the listener acts. */
        data object NotOnAir : Outage
    }

    private sealed interface Listener {
        /** Audio has been coming out without a break from [since]. */
        data class Playing(val since: ComparableTimeMark) : Listener
        data object Waiting : Listener
        data object Paused : Listener
    }

    /** The item the listener picked, as far as the rules care. */
    private sealed interface Item {
        val pick: Pick?

        /** Nothing, a replay or a podcast episode: a missing stream is an ordinary failure. */
        data class NotLive(override val pick: Pick?) : Item

        /** A live broadcast that has given no audio since it was picked. */
        data class LiveSilent(override val pick: Pick) : Item

        /** A live broadcast that has given audio since it was picked: whatever fails now is a drop. */
        data class LiveHeard(override val pick: Pick) : Item
    }

    private sealed interface Event {
        data class ListeningChanged(val to: Listening, val now: ComparableTimeMark) : Event
        data class ItemSet(val pick: Pick?) : Event
        data object Reset : Event
    }

    companion object {
        val WINDOW: Duration = 10.minutes

        /** The limit for a retry that would go out at or after the broadcast's scheduled end. */
        val PAST_END_WINDOW: Duration = 2.minutes

        /** This much unbroken audio ends an outage. Less, and the next failure continues it. */
        val STABLE: Duration = 30.seconds

        /**
         * This long without a failure also ends one, audio or not: while a stream is really
         * down, failures come at most a backoff step plus a network timeout apart.
         */
        val LAPSE: Duration = 60.seconds

        /** A paused player gets the stock player's few tries, then leaves the network alone. */
        const val PAUSED_TRIES = 3

        /** With nothing answering, or with audio still playing, a retry costs little: keep it short. */
        val PROBE_DELAY: Duration = 2.seconds
        val BACKOFF: List<Duration> = listOf(2.seconds, 4.seconds, 8.seconds, 15.seconds)

        /**
         * Answers that mean nothing is there, from a live broadcast with no audio yet. Measured
         * 2026-12-05: JW Player HLS answered 404 for hours inside a listed window, and an
         * Icecast-style stream 502 an hour before its game. Any other status gets the usual rules.
         */
        val NOT_ON_AIR_STATUSES = setOf(404, 502)

        /** How long those answers are retried, from the first, before the verdict. With the backoff they come at about 0, 0, 2 and 6 seconds. */
        val NOT_ON_AIR_WINDOW: Duration = 10.seconds

        // Every transition is in next() and in Answers, all pure. No event is invalid in any
        // state, so nothing is rejected.

        private fun next(state: State, event: Event): State = when (event) {
            is Event.ListeningChanged -> state.listeningChanged(event)

            is Event.ItemSet ->
                if (event.pick == state.item.pick) state else State(Outage.None, state.listener, itemFor(event.pick))

            Event.Reset -> state.copy(outage = Outage.None)
        }

        /** This state once what the listener gets changes as [event] says: the outage may heal, and audio makes a live item heard. */
        private fun State.listeningChanged(event: Event.ListeningChanged): State {
            val healed = outage.healedBy(listener, event.now)
            return when (event.to) {
                // Repeated reports must not restart the stretch of audio.
                Listening.Playing -> State(healed, listener as? Listener.Playing ?: Listener.Playing(event.now), item.heard())

                Listening.Waiting -> State(healed, Listener.Waiting, item)

                Listening.Paused -> State(healed, Listener.Paused, item)
            }
        }

        private fun itemFor(pick: Pick?): Item = if (pick != null && pick.live) Item.LiveSilent(pick) else Item.NotLive(pick)

        private fun Item.heard(): Item = when (this) {
            is Item.NotLive, is Item.LiveHeard -> this
            is Item.LiveSilent -> Item.LiveHeard(pick)
        }

        // A stream that plays a few seconds and fails again is still the same outage. Otherwise
        // one that keeps dropping right after connecting would be retried forever.
        private fun Outage.healedBy(listener: Listener, now: ComparableTimeMark): Outage = when (this) {
            Outage.None, Outage.GaveUp, Outage.NotOnAir -> this

            // The player reports an error before it reports that the audio stopped, so a drop
            // after a long steady stretch arrives here already recorded. That one stays open.
            is Outage.Failing -> if (listener.isSteady(now) && now - lastFailure >= STABLE) Outage.None else this
        }

        private fun Listener.isSteady(now: ComparableTimeMark): Boolean = when (this) {
            is Listener.Playing -> now - since >= STABLE
            Listener.Waiting, Listener.Paused -> false
        }

        /** A drop and a late wait are the events with an answer, so each returns it next to the new state. */
        private object Answers {
            fun drop(state: State, now: ComparableTimeMark, endsIn: Duration?, failure: Failure): Pair<State, Decision> = when (val current = state.outage) {
                Outage.GaveUp -> state to Decision.GiveUp

                Outage.NotOnAir -> state to Decision.NotOnAir

                Outage.None -> judged(state, Outage.Open(now, attempts = 0, lastFailure = now), now, endsIn, failure)

                is Outage.Failing -> {
                    val failing = if (now - current.lastFailure >= LAPSE) Outage.Open(now, attempts = 0, lastFailure = now) else current
                    judged(state, failing, now, endsIn, failure)
                }
            }

            fun waitStarted(state: State, now: ComparableTimeMark, endsIn: Duration?, delay: Duration): Pair<State, Decision> = when (val outage = state.outage) {
                Outage.GaveUp -> state to Decision.GiveUp

                Outage.NotOnAir -> state to Decision.NotOnAir

                // The listener acted, or the audio held, since the wait was granted: no silence to limit.
                Outage.None -> state to Decision.Retry(delay)

                is Outage.Failing -> outage.waited(state, now, endsIn, delay)
            }

            /** A drop in [failing], the outage it opened or continues. */
            private fun judged(state: State, failing: Outage.Failing, now: ComparableTimeMark, endsIn: Duration?, failure: Failure): Pair<State, Decision> {
                val refused = when (state.listener) {
                    // A paused player keeps its three tries and is never told "not on air".
                    Listener.Paused -> false

                    Listener.Waiting, is Listener.Playing -> state.item.notStartedBy(failure)
                }
                val outage = failing.withRefusal(refused, now)
                // While the listener hears steady audio the limit does not run. If this failure
                // turns into silence, it counts from here.
                val steady = state.listener.isSteady(now)
                val since = if (steady) now else outage.since
                val delay = outage.retryDelay(failure, steady)
                // Judged like the limits, at the moment the retry would go out.
                val notOnAir = outage.notOnAirAt(refused, retryAt = now + delay)
                val decision = when (state.listener) {
                    Listener.Paused -> if (outage.attempts >= PAUSED_TRIES) Decision.GiveUp else Decision.Retry(delay)

                    Listener.Waiting, is Listener.Playing -> when {
                        notOnAir -> Decision.NotOnAir
                        outOfTime(since, now, endsIn, delay) -> Decision.GiveUp
                        else -> Decision.Retry(delay)
                    }
                }
                return state.copy(outage = outage.after(decision, newSince = since, now = now)) to decision
            }

            /** A [delay] wait in this outage, granted earlier, that starts only at [now]. */
            private fun Outage.Failing.waited(state: State, now: ComparableTimeMark, endsIn: Duration?, delay: Duration): Pair<State, Decision> = when (state.listener) {
                // Its tries were counted when the wait was granted.
                Listener.Paused -> state to Decision.Retry(delay)

                Listener.Waiting, is Listener.Playing ->
                    if (outOfTime(since, now, endsIn, delay)) {
                        state.copy(outage = Outage.GaveUp) to Decision.GiveUp
                    } else {
                        state to Decision.Retry(delay)
                    }
            }

            /** Whether [failure] is this item's server saying nothing is there before any audio came: not started. */
            private fun Item.notStartedBy(failure: Failure): Boolean = when (this) {
                is Item.LiveSilent -> failure is Failure.HttpStatus && failure.code in NOT_ON_AIR_STATUSES
                is Item.NotLive, is Item.LiveHeard -> false
            }

            /** Refused from [now] when this failure is the server's first refusal, [refused]. One refused already stays so. */
            private fun Outage.Failing.withRefusal(refused: Boolean, now: ComparableTimeMark): Outage.Failing = when (this) {
                is Outage.Open -> if (refused) Outage.Refused(since, attempts = 0, lastFailure, refusedSince = now) else this
                is Outage.Refused -> this
            }

            /** The wait before this outage's next retry: none before its first. */
            private fun Outage.Failing.retryDelay(failure: Failure, steady: Boolean): Duration = when {
                attempts == 0 -> Duration.ZERO
                failure == Failure.Unreachable || steady -> PROBE_DELAY
                else -> BACKOFF[(attempts - 1).coerceAtMost(BACKOFF.lastIndex)]
            }

            /** Whether this failure, a refusal when [refused], would be retried at [retryAt], past the window refusals get. */
            private fun Outage.Failing.notOnAirAt(refused: Boolean, retryAt: ComparableTimeMark): Boolean = when (this) {
                is Outage.Refused -> refused && retryAt - refusedSince >= NOT_ON_AIR_WINDOW
                is Outage.Open -> false
            }

            /** This outage after [decision]: one more attempt, its silence counted from [newSince], or the verdict. */
            private fun Outage.Failing.after(decision: Decision, newSince: ComparableTimeMark, now: ComparableTimeMark): Outage = when (decision) {
                is Decision.Retry -> when (this) {
                    is Outage.Open -> copy(since = newSince, attempts = attempts + 1, lastFailure = now)
                    is Outage.Refused -> copy(since = newSince, attempts = attempts + 1, lastFailure = now)
                }

                Decision.GiveUp -> Outage.GaveUp

                Decision.NotOnAir -> Outage.NotOnAir
            }

            /**
             * Judged at the moment the retry would go out, so none lands past the limit. That moment
             * also decides which limit applies, so an outage running across the scheduled end is held
             * to the shorter one from its first retry past it, still counted from [since].
             */
            private fun outOfTime(since: ComparableTimeMark, now: ComparableTimeMark, endsIn: Duration?, delay: Duration): Boolean {
                val window = if (endsIn != null && delay >= endsIn) PAST_END_WINDOW else WINDOW
                return now + delay - since >= window
            }
        }
    }
}
