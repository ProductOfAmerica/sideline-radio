package app.sideline.radio.playback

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
 * Times are milliseconds on a clock that never jumps (elapsed real time), so a correction of
 * the wall clock cannot stretch or cut the window. Holds no Android types, so the rules can be
 * tested on the JVM. Called from the playback thread and the main thread, hence the locking.
 */
class ReconnectTracker {

    private var state = State(Outage.None, Listener.Paused, Item.NotLive(pick = null))

    sealed interface Decision {
        data class Retry(val delayMs: Long) : Decision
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
    fun onListeningChanged(listening: Listening, nowMs: Long) {
        state = next(state, Event.ListeningChanged(listening, nowMs))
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
     * @param endsInMs time left until the broadcast's scheduled end, when the API gave one
     */
    @Synchronized
    fun onDropped(nowMs: Long, endsInMs: Long?, failure: Failure): Decision {
        val (after, decision) = Answers.drop(state, nowMs, endsInMs, failure)
        state = after
        return decision
    }

    /**
     * A retry already granted by [onDropped] starts its [delayMs] wait only now, later than it
     * was judged at. Judges it again without counting another attempt.
     */
    @Synchronized
    fun onWaitStarted(nowMs: Long, endsInMs: Long?, delayMs: Long): Decision {
        val (after, decision) = Answers.waitStarted(state, nowMs, endsInMs, delayMs)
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
         * Failing. [sinceMs] is where the silence, and so the limit, counts from, [attempts]
         * the retries already granted, [lastFailureMs] when the latest failure came in.
         */
        sealed interface Failing : Outage {
            val sinceMs: Long
            val attempts: Int
            val lastFailureMs: Long
        }

        data class Open(override val sinceMs: Long, override val attempts: Int, override val lastFailureMs: Long) : Failing

        /**
         * Failing, and the server of a live broadcast with no audio yet has answered that nothing
         * is there, first at [refusedSinceMs]. That answer starts the short try before [NotOnAir]:
         * [attempts] count from it, so the try is a few attempts whatever failed before. Audio
         * shorter than [STABLE_MS] does not end it, but once the item has played, its failures
         * are drops.
         */
        data class Refused(
            override val sinceMs: Long,
            override val attempts: Int,
            override val lastFailureMs: Long,
            val refusedSinceMs: Long,
        ) : Failing

        /** Out of time. Every further failure gets the same answer until the listener acts. */
        data object GaveUp : Outage

        /** The broadcast has not started. Every further failure gets the same answer until the listener acts. */
        data object NotOnAir : Outage
    }

    private sealed interface Listener {
        /** Audio has been coming out without a break since [sinceMs]. */
        data class Playing(val sinceMs: Long) : Listener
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
        data class ListeningChanged(val to: Listening, val nowMs: Long) : Event
        data class ItemSet(val pick: Pick?) : Event
        data object Reset : Event
    }

    companion object {
        const val WINDOW_MS = 10 * 60_000L

        /** The limit for a retry that would go out at or after the broadcast's scheduled end. */
        const val PAST_END_WINDOW_MS = 2 * 60_000L

        /** This much unbroken audio ends an outage. Less, and the next failure continues it. */
        const val STABLE_MS = 30_000L

        /**
         * This long without a failure also ends one, audio or not: while a stream is really
         * down, failures come at most a backoff step plus a network timeout apart.
         */
        const val LAPSE_MS = 60_000L

        /** A paused player gets the stock player's few tries, then leaves the network alone. */
        const val PAUSED_TRIES = 3

        /** With nothing answering, or with audio still playing, a retry costs little: keep it short. */
        const val PROBE_DELAY_MS = 2_000L
        val BACKOFF_MS = listOf(2_000L, 4_000L, 8_000L, 15_000L)

        /**
         * Answers that mean nothing is there, from a live broadcast with no audio yet. Measured
         * 2026-12-05: JW Player HLS answered 404 for hours inside a listed window, and an
         * Icecast-style stream 502 an hour before its game. Any other status gets the usual rules.
         */
        val NOT_ON_AIR_STATUSES = setOf(404, 502)

        /** How long those answers are retried, from the first, before the verdict. With the backoff they come at about 0, 0, 2 and 6 seconds. */
        const val NOT_ON_AIR_WINDOW_MS = 10_000L

        // Every transition is in next() and in Answers, all pure. No event is invalid in any
        // state, so nothing is rejected.

        private fun next(state: State, event: Event): State = when (event) {
            is Event.ListeningChanged -> {
                val listener = when (event.to) {
                    // Repeated reports must not restart the stretch of audio.
                    Listening.Playing -> state.listener as? Listener.Playing ?: Listener.Playing(event.nowMs)

                    Listening.Waiting -> Listener.Waiting

                    Listening.Paused -> Listener.Paused
                }
                val item = when (event.to) {
                    Listening.Playing -> state.item.heard()
                    Listening.Waiting, Listening.Paused -> state.item
                }
                State(state.outage.healedBy(state.listener, event.nowMs), listener, item)
            }

            is Event.ItemSet ->
                if (event.pick == state.item.pick) state else State(Outage.None, state.listener, itemFor(event.pick))

            Event.Reset -> state.copy(outage = Outage.None)
        }

        private fun itemFor(pick: Pick?): Item = if (pick != null && pick.live) Item.LiveSilent(pick) else Item.NotLive(pick)

        private fun Item.heard(): Item = when (this) {
            is Item.NotLive, is Item.LiveHeard -> this
            is Item.LiveSilent -> Item.LiveHeard(pick)
        }

        // A stream that plays a few seconds and fails again is still the same outage. Otherwise
        // one that keeps dropping right after connecting would be retried forever.
        private fun Outage.healedBy(listener: Listener, nowMs: Long): Outage = when (this) {
            Outage.None, Outage.GaveUp, Outage.NotOnAir -> this

            // The player reports an error before it reports that the audio stopped, so a drop
            // after a long steady stretch arrives here already recorded. That one stays open.
            is Outage.Failing -> if (listener.isSteady(nowMs) && nowMs - lastFailureMs >= STABLE_MS) Outage.None else this
        }

        private fun Listener.isSteady(nowMs: Long): Boolean = when (this) {
            is Listener.Playing -> nowMs - sinceMs >= STABLE_MS
            Listener.Waiting, Listener.Paused -> false
        }

        /** A drop and a late wait are the events with an answer, so each returns it next to the new state. */
        private object Answers {
            fun drop(state: State, nowMs: Long, endsInMs: Long?, failure: Failure): Pair<State, Decision> = when (val current = state.outage) {
                Outage.GaveUp -> state to Decision.GiveUp

                Outage.NotOnAir -> state to Decision.NotOnAir

                Outage.None -> judged(state, Outage.Open(nowMs, attempts = 0, lastFailureMs = nowMs), nowMs, endsInMs, failure)

                is Outage.Failing -> {
                    val failing = if (nowMs - current.lastFailureMs >= LAPSE_MS) Outage.Open(nowMs, attempts = 0, lastFailureMs = nowMs) else current
                    judged(state, failing, nowMs, endsInMs, failure)
                }
            }

            fun waitStarted(state: State, nowMs: Long, endsInMs: Long?, delayMs: Long): Pair<State, Decision> = when (val outage = state.outage) {
                Outage.GaveUp -> state to Decision.GiveUp

                Outage.NotOnAir -> state to Decision.NotOnAir

                // The listener acted, or the audio held, since the wait was granted: no silence to limit.
                Outage.None -> state to Decision.Retry(delayMs)

                is Outage.Failing -> when (state.listener) {
                    // Its tries were counted when the wait was granted.
                    Listener.Paused -> state to Decision.Retry(delayMs)

                    Listener.Waiting, is Listener.Playing ->
                        if (outOfTime(outage.sinceMs, nowMs, endsInMs, delayMs)) {
                            state.copy(outage = Outage.GaveUp) to Decision.GiveUp
                        } else {
                            state to Decision.Retry(delayMs)
                        }
                }
            }

            /** A drop in [failing], the outage it opened or continues. */
            private fun judged(state: State, failing: Outage.Failing, nowMs: Long, endsInMs: Long?, failure: Failure): Pair<State, Decision> {
                val refused = when (state.listener) {
                    // A paused player keeps its three tries and is never told "not on air".
                    Listener.Paused -> false

                    Listener.Waiting, is Listener.Playing -> state.item.notStartedBy(failure)
                }
                val outage = failing.withRefusal(refused, nowMs)
                // While the listener hears steady audio the limit does not run. If this failure
                // turns into silence, it counts from here.
                val steady = state.listener.isSteady(nowMs)
                val sinceMs = if (steady) nowMs else outage.sinceMs
                val delayMs = outage.retryDelayMs(failure, steady)
                // Judged like the limits, at the moment the retry would go out.
                val notOnAir = outage.notOnAirAt(refused, retryAtMs = nowMs + delayMs)
                val decision = when (state.listener) {
                    Listener.Paused -> if (outage.attempts >= PAUSED_TRIES) Decision.GiveUp else Decision.Retry(delayMs)

                    Listener.Waiting, is Listener.Playing -> when {
                        notOnAir -> Decision.NotOnAir
                        outOfTime(sinceMs, nowMs, endsInMs, delayMs) -> Decision.GiveUp
                        else -> Decision.Retry(delayMs)
                    }
                }
                return state.copy(outage = outage.after(decision, newSinceMs = sinceMs, nowMs = nowMs)) to decision
            }

            /** Whether [failure] is this item's server saying nothing is there before any audio came: not started. */
            private fun Item.notStartedBy(failure: Failure): Boolean = when (this) {
                is Item.LiveSilent -> failure is Failure.HttpStatus && failure.code in NOT_ON_AIR_STATUSES
                is Item.NotLive, is Item.LiveHeard -> false
            }

            /** Refused from [nowMs] when this failure is the server's first refusal, [refused]. One refused already stays so. */
            private fun Outage.Failing.withRefusal(refused: Boolean, nowMs: Long): Outage.Failing = when (this) {
                is Outage.Open -> if (refused) Outage.Refused(sinceMs, attempts = 0, lastFailureMs, refusedSinceMs = nowMs) else this
                is Outage.Refused -> this
            }

            /** The wait before this outage's next retry: none before its first. */
            private fun Outage.Failing.retryDelayMs(failure: Failure, steady: Boolean): Long = when {
                attempts == 0 -> 0
                failure == Failure.Unreachable || steady -> PROBE_DELAY_MS
                else -> BACKOFF_MS[(attempts - 1).coerceAtMost(BACKOFF_MS.lastIndex)]
            }

            /** Whether this failure, a refusal when [refused], would be retried at [retryAtMs], past the window refusals get. */
            private fun Outage.Failing.notOnAirAt(refused: Boolean, retryAtMs: Long): Boolean = when (this) {
                is Outage.Refused -> refused && retryAtMs - refusedSinceMs >= NOT_ON_AIR_WINDOW_MS
                is Outage.Open -> false
            }

            /** This outage after [decision]: one more attempt, its silence counted from [newSinceMs], or the verdict. */
            private fun Outage.Failing.after(decision: Decision, newSinceMs: Long, nowMs: Long): Outage = when (decision) {
                is Decision.Retry -> when (this) {
                    is Outage.Open -> copy(sinceMs = newSinceMs, attempts = attempts + 1, lastFailureMs = nowMs)
                    is Outage.Refused -> copy(sinceMs = newSinceMs, attempts = attempts + 1, lastFailureMs = nowMs)
                }

                Decision.GiveUp -> Outage.GaveUp

                Decision.NotOnAir -> Outage.NotOnAir
            }

            /**
             * Judged at the moment the retry would go out, so none lands past the limit. That moment
             * also decides which limit applies, so an outage running across the scheduled end is held
             * to the shorter one from its first retry past it, still counted from [sinceMs].
             */
            private fun outOfTime(sinceMs: Long, nowMs: Long, endsInMs: Long?, delayMs: Long): Boolean {
                val windowMs = if (endsInMs != null && delayMs >= endsInMs) PAST_END_WINDOW_MS else WINDOW_MS
                return nowMs + delayMs - sinceMs >= windowMs
            }
        }
    }
}
