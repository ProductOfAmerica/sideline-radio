package app.sideline.radio.core

import app.sideline.radio.rules.Playable

/** The item of [id], live or not, as the player loads it: its own facts only, as a test gives what is playing. */
internal fun loaded(id: String, title: String? = null, isLive: Boolean = true): Playable = Playable(id = id, streamUrl = "https://example.com/$id.m3u8", title = title, subtitle = null, artworkUrl = null, isLive = isLive, description = null)
