package app.sideline.radio.core

import app.sideline.radio.data.Chip
import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.lists.LiveDay
import kotlinx.coroutines.awaitCancellation

/**
 * What a surface lists, which the core reads for two things: the next moment one of its rows reads otherwise (the one
 * "wake at", [CoreStep.WakeAt]), and the rows whose live scores it wants ([CoreState.followed]). Each surface's own
 * selector makes what it shows; this says only which broadcasts that reads.
 */
sealed interface Listed {
    /** Broadcasts the surface holds itself: a game's sheet, a school's day. Their live scores are followed only while [wantsScores]. */
    data class Own(val items: List<ContentItem>, val wantsScores: Boolean = true) : Listed

    /**
     * The widget's games, as the catalog holds them for it ([widgetGames]): the game-time service. Their live scores are
     * followed only while [wantsScores]: the service lets them go while the display is off.
     */
    data class Widget(val wantsScores: Boolean) : Listed

    /** The followed games ([ScoreCards.games]): the game-time service. Their live scores are followed only while [wantsScores]. */
    data class Cards(val wantsScores: Boolean) : Listed

    /** What a search found, [items], with today's list as the catalog keeps it ([todayListed]) lending their logos: Search. */
    data class Found(val items: List<ContentItem>) : Listed

    /** Today's list as the catalog holds it, whole: drive mode. */
    data object Today : Listed

    /** Live: today's list and the week as the catalog holds them, and the live scores of the rows of [day] its chip keeps. */
    data class Live(val day: LiveDay, val todayChip: Chip?, val weekChip: Chip?) : Listed
}

/** What changes what the surfaces list, and the clock's wake. */
sealed interface SurfaceEvent : CoreEvent {
    /** Surface [surface] ([Core.surface]) lists [listed] from now on; null once it is gone. */
    data class Lists(val surface: Int, val listed: Listed?) : SurfaceEvent

    /** Surface [surface] is on screen, or for a host its list wanted, from now on: [shown] or not. */
    data class Shown(val surface: Int, val shown: Boolean) : SurfaceEvent

    /** The moment the last [CoreStep.WakeAt] named has come, or the phone woke, having maybe slept through it. */
    data object Woke : SurfaceEvent
}

/** Posts that [surface] is on screen, and once cancelled that it no longer is: called for as long as a screen is started. */
suspend fun Core.shown(surface: Int): Nothing {
    post(SurfaceEvent.Shown(surface, shown = true))
    try {
        awaitCancellation()
    } finally {
        post(SurfaceEvent.Shown(surface, shown = false))
    }
}
