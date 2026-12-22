package app.sideline.radio.playback

import app.sideline.radio.data.scores.Board
import app.sideline.radio.data.scores.FeedEvent
import app.sideline.radio.data.scores.FeedKey
import app.sideline.radio.data.scores.FeedTeam
import app.sideline.radio.data.scores.Phase
import app.sideline.radio.data.scores.TopicState
import app.sideline.radio.data.scores.topicsOf
import kotlin.time.Instant

private val TIP_OFF = Instant.parse("2026-12-12T19:30:00Z")

/** One game as each of its two crews' broadcasts keys it, and another game. */
internal val OKLAHOMA_STATE_HOSTS = FeedKey(sport = "mbball", start = TIP_OFF, home = "Oklahoma State", away = "Oklahoma")
internal val OKLAHOMA_HOSTS = FeedKey(sport = "mbball", start = TIP_OFF, home = "Oklahoma", away = "Oklahoma State")
internal val TEXAS_HOSTS = FeedKey(sport = "mbball", start = TIP_OFF, home = "Texas", away = "Baylor")

/** The feed's game of [key], in [phase]. */
internal fun game(key: FeedKey, phase: Phase = Phase.In): FeedEvent {
    val teams = listOf(checkNotNull(key.home), key.away).map { name -> FeedTeam(id = name, location = name, shortDisplayName = name, abbreviation = name, score = "0") }
    return FeedEvent(uid = "${key.home} v ${key.away}", start = key.start, phase = phase, shortDetail = "", teams = teams)
}

/** A board whose basketball topic holds [games]. */
internal fun boardWith(vararg games: FeedEvent): Board = Board(mapOf(topicsOf("mbball").single() to TopicState.Current(games.toList())))
