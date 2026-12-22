package app.sideline.radio.widget

/**
 * The game-time service's follow of its games, the widget's and the followed ones, while one runs: begun at the start [firstStartId], with [newestStartId] the
 * newest start the service was given since. Android numbers a service's starts upward.
 */
internal data class GameTimeFollow(val firstStartId: Int, val newestStartId: Int)

/** After the start [startId]: a follow begins when none runs ([this] null), and one running takes the start. */
internal fun GameTimeFollow?.started(startId: Int): GameTimeFollow = this?.copy(newestStartId = startId) ?: GameTimeFollow(firstStartId = startId, newestStartId = startId)

/**
 * The follow to run once this one ends: none when no start came since it began, and the service stops unless Android
 * holds a start newer than [GameTimeFollow.newestStartId] (Service.stopSelfResult). A start that came while it ran may have
 * come after it found nothing more to follow, which this cannot tell from one that came before, so the games are
 * followed again; a follow that finds nothing to follow ends at once.
 */
internal fun GameTimeFollow.ended(): GameTimeFollow? = if (newestStartId == firstStartId) null else GameTimeFollow(firstStartId = newestStartId, newestStartId = newestStartId)
