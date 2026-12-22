package app.sideline.radio.core

import app.sideline.radio.data.scores.ListenEvent

/** What changes the [CoreState]. */
sealed interface CoreEvent {
    data class Attached(val host: Host) : CoreEvent

    /** [host] detached; for a screen, [rotating] when it stopped only to start again at once in a new configuration, as for a rotation. */
    data class Detached(val host: Host, val rotating: Boolean = false) : CoreEvent

    /** The stars' store gave [stars]. */
    data class StarsRead(val stars: Set<String>) : CoreEvent

    /** The switches' store gave [switches]. */
    data class SwitchesRead(val switches: Switches) : CoreEvent

    /** The media service's player reported [playing], whose item carries none of its facts: the state gives it those it holds ([withFacts]). */
    data class PlayerChanged(val playing: NowPlaying) : CoreEvent

    /** The media service's player was heard as [event] says, which decides the playing game's hold ([CoreState.hold]). */
    data class Listened(val event: ListenEvent) : CoreEvent

    /** The media service's sleep timer is now [timer]: set, changed, or gone when null. */
    data class SleepTimerChanged(val timer: SleepTimer?) : CoreEvent

    /** The snapshot kept on this device was read at process start: [snapshot], or null when there is none to use ([snapshotFrom]). */
    data class SnapshotRead(val snapshot: Snapshot?) : CoreEvent
}
