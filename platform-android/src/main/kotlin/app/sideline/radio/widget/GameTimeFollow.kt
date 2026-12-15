package app.sideline.radio.widget

/**
 * The game-time service's follow of the widget's games while one runs: begun at the start [begunAt], with [newest] the
 * newest start the service was given since. Android numbers a service's starts upward.
 */
internal data class GameTimeFollow(val begunAt: Int, val newest: Int)

/** After the start [startId]: a follow begins when none runs ([this] null), and one running takes the start. */
internal fun GameTimeFollow?.started(startId: Int): GameTimeFollow = this?.copy(newest = startId) ?: GameTimeFollow(begunAt = startId, newest = startId)

/**
 * The follow to run once this one ends: none when no start came since it began, and the service stops unless Android
 * holds a start newer than [GameTimeFollow.newest] (Service.stopSelfResult). A start that came while it ran may have
 * come after it found nothing more to follow, which this cannot tell from one that came before, so the widget's games
 * are followed again; a follow that finds nothing to follow ends at once.
 */
internal fun GameTimeFollow.ended(): GameTimeFollow? = if (newest == begunAt) null else GameTimeFollow(begunAt = newest, newest = newest)
