package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.data.api.streamUrl
import kotlin.time.Instant

/**
 * The stream addresses of the broadcasts in today's list that a tap could start now, while a screen is attached. Empty
 * without one: nothing can be tapped, and the process then does no more than what started it asked.
 */
fun CoreState.streamsOnAir(): Set<String> {
    if (Host.Screen !in hosts) return emptySet()
    return catalog.todayListed(now).orEmpty().filter { item -> item.hasOpened(now) }.mapNotNullTo(mutableSetOf(), ContentItem::streamUrl)
}

private fun ContentItem.hasOpened(now: Instant): Boolean = isLive && publishDate <= now
