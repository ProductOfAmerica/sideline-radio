package app.sideline.radio.core

import app.sideline.radio.rules.Playable
import kotlin.time.Instant

/** What the [Core] hands its owner to carry out. */
sealed interface CoreStep {
    /**
     * A request that reaches the network for content. Never emitted unless a [Host.Screen] or [Host.Playback] is
     * attached, but for the starred teams' week, which the [Host.DailyJob] may ask for too ([mayFetch]).
     */
    sealed interface Fetch : CoreStep

    /**
     * Request [request] for [list], whose answer or failure comes back as the [CatalogEvent] of its list. [revalidate]
     * checks it with the server, as a pull to refresh does, where otherwise the HTTP cache may answer. [teams] are
     * those [CatalogList.Starred] asks about, sorted; none for the other lists.
     */
    data class FetchList(val list: CatalogList, val request: Long, val revalidate: Boolean, val teams: List<String> = emptyList()) : Fetch

    /** Post [SurfaceEvent.Woke] at [at], in place of any wake asked for before; at none when null. */
    data class WakeAt(val at: Instant?) : CoreStep

    /** Keep [snapshot] on this device in place of the one kept. Needs no host: it reaches only the device. */
    data class Persist(val snapshot: Snapshot) : CoreStep

    /** Hand [item] to the player, through the screens' link to the media session. Never emitted unless a [Host.Screen] is attached. */
    data class Play(val item: Playable) : CoreStep

    /**
     * Carry out the reminders' [steps] in order, after [snapshot] is kept on this device when the turn changed it (in place
     * of a [Persist]), and stop at a write that fails: [Reminding]. [tickets] are the [ReminderEvent]s it settles, and
     * [answered] whether every list their refresh asked for was answered. Needs no host: it reaches only the device.
     */
    data class Remind(val steps: List<ReminderStep>, val tickets: Set<Long> = emptySet(), val answered: Boolean = true, val snapshot: Snapshot? = null) : CoreStep
}
