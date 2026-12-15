package app.sideline.radio.playback

import app.sideline.radio.rules.Playable

/** The item of [id] as the player loads it, with only the facts a test gives. */
fun loaded(id: String, isLive: Boolean = false, title: String? = null, subtitle: String? = null): Playable = Playable(id = id, streamUrl = "https://example.com/$id", title = title, subtitle = subtitle, artworkUrl = null, isLive = isLive, description = null)
