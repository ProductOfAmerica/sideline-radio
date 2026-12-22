package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.scores.LastSeen
import kotlin.time.Instant

/**
 * What the core keeps on this device for the next process: today's list as last answered, the last scores, the
 * starred teams' broadcasts the reminders know, the widget's plan and the followed games. Read in at process start
 * ([CoreEvent.SnapshotRead]) and written by [CoreStep.Persist] or before a [CoreStep.Remind], as one document with a
 * version ([snapshotText]).
 */
data class Snapshot(
    val today: KeptToday? = null,
    /** The games each topic of the live scores held when last written, by topic: a current topic's as at that write. */
    val scores: Map<String, LastSeen> = emptyMap(),
    /** The reminders' known broadcasts ([RemindersPlan.known]). */
    val starred: List<ContentItem> = emptyList(),
    val widget: KeptWidget = KeptWidget(),
    /** The followed games ([ScoreCards.games]). */
    val followedGames: List<ContentItem> = emptyList(),
)

/** Today's list as answered at [savedAt], whole: a restore leaves out what is too old or has ended ([restoredWith]). */
data class KeptToday(val items: List<ContentItem>, val savedAt: Instant)

/** The widget's plan as kept: when it is drawn again ([WidgetPlan.redrawAt]) and the games it last drew ([WidgetPlan.kept]). */
data class KeptWidget(val redrawAt: Instant? = null, val drawn: Map<String, LastSeen> = emptyMap())
