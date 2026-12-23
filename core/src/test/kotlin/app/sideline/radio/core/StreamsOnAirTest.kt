package app.sideline.radio.core

import app.sideline.radio.data.api.ContentItem
import app.sideline.radio.rules.LastRefresh
import app.sideline.radio.rules.Load
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class StreamsOnAirTest {

    private val now = Instant.parse("2026-12-23T19:00:00Z")
    private val onAir = ContentItem(contentUid = "on-air", type = "av", publishDate = now - 1.hours, expireDate = now + 2.hours, isLive = true, playbackFormats = stream("on-air"))

    @Test
    fun `the streams a tap could start now are given, each once`() {
        val linked = onAir.copy(contentUid = "linked")
        val untimed = onAir.copy(contentUid = "untimed", expireDate = null, playbackFormats = stream("untimed"))
        val later = onAir.copy(contentUid = "later", publishDate = now + 1.hours, playbackFormats = stream("later"))
        val over = onAir.copy(contentUid = "over", expireDate = now, playbackFormats = stream("over"))
        val withNone = onAir.copy(contentUid = "none", playbackFormats = emptyMap())
        val state = listing(onAir, linked, untimed, later, over, withNone).copy(hosts = Hosts().attach(Host.Screen))
        assertEquals(setOf("https://radio.example/on-air", "https://radio.example/untimed"), state.streamsOnAir())
    }

    @Test
    fun `none is given while no screen is there to tap, whatever else runs`() {
        val state = listing(onAir).copy(hosts = Hosts().attach(Host.Playback).attach(Host.GameTime))
        assertEquals(emptySet<String>(), state.streamsOnAir())
    }

    private fun stream(name: String) = mapOf("MobileH264" to "https://radio.example/$name")

    private fun listing(vararg items: ContentItem) = stateAt(now, catalog = Catalog(today = Listing(load = Load.Loaded(items.toList(), LastRefresh.Ok), asOf = now)))
}
