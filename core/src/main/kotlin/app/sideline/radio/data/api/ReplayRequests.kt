package app.sideline.radio.data.api

import app.sideline.radio.time.truncatedTo
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** Tennessee's two basketball teams alone made four replays in the week to 2026-12-04, so ten reach back a week or two. */
private const val LATEST_REPLAYS_TAKE = 10

/** The latest [LATEST_REPLAYS_TAKE] finished audio broadcasts that [filters] keeps, newest first. */
fun replaysRequest(now: Instant, filters: List<ContextFilter>): ContentRequest = content(
    "includeParentContent" to "1",
    typeParameter(ContentType.Broadcast),
    "streamType" to "audio",
    "order" to "publishDate",
    "orderDirection" to "DESC",
    "isLive" to "false",
    "dateBefore" to hourAfter(now).toString(),
    "take" to LATEST_REPLAYS_TAKE.toString(),
    "contexts" to encodeContexts(filters),
)

/** The first page of finished audio broadcasts that [filters] keeps, newest first. Older pages come from [replaysBeforeRequest]. */
fun latestReplaysRequest(now: Instant, filters: List<ContextFilter>): ContentRequest = replaysBeforeRequest(hourAfter(now), filters)

/**
 * The page of finished broadcasts that [filters] keeps archived before [before], newest first. The next page is asked
 * for before the oldest shown ([nextPageBefore]); it can repeat some of them ([plusPage]). Archives reach back at least
 * 90 days.
 */
fun replaysBeforeRequest(before: Instant, filters: List<ContextFilter>): ContentRequest = content(
    "includeParentContent" to "1",
    typeParameter(ContentType.Broadcast),
    "streamType" to "audio",
    "order" to "publishDate",
    "orderDirection" to "DESC",
    "isLive" to "false",
    "dateBefore" to before.toString(),
    // About 5.3 KB each, uncompressed; 50 reached four hours back on a Saturday evening.
    "take" to PAGE_TAKE.toString(),
    "contexts" to encodeContexts(filters),
)

/**
 * A replay list's bound: [now] rounded up to the hour, so repeat calls share a URL. Every saved archive entered the API
 * with a publishDate already past (createdAt is later), so the rounding adds none.
 */
private fun hourAfter(now: Instant): Instant = now.truncatedTo(1.hours) + 1.hours
