package app.sideline.radio.data.api

import kotlin.time.Instant

/** The latest ten finished audio broadcasts that [filters] keeps, newest first ([replaysRequest]). */
suspend fun ContentApi.replays(now: Instant, filters: List<ContextFilter>): List<ContentItem> = list(replaysRequest(now, filters))

/** The first page of finished audio broadcasts, newest first ([latestReplaysRequest]). Older pages come from [replaysBefore]. */
suspend fun ContentApi.latestReplays(now: Instant, filters: List<ContextFilter> = emptyList()): List<ContentItem> = list(latestReplaysRequest(now, filters))

/** The page of finished broadcasts archived before [before], newest first ([replaysBeforeRequest]). */
suspend fun ContentApi.replaysBefore(before: Instant, filters: List<ContextFilter> = emptyList()): List<ContentItem> = list(replaysBeforeRequest(before, filters))
