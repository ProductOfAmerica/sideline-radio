package app.sideline.radio.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import app.sideline.radio.core.Clock
import app.sideline.radio.core.Core
import app.sideline.radio.core.Picked
import app.sideline.radio.core.PlayEvent
import app.sideline.radio.core.PlayFrom
import app.sideline.radio.core.card
import app.sideline.radio.core.play
import app.sideline.radio.core.resumed
import app.sideline.radio.data.ListeningHistory
import app.sideline.radio.data.resumeAt
import java.io.IOException
import kotlin.time.Duration

/**
 * The items the media session starts by itself: an id a car or a headset asks for, what the words of a voice request
 * name, and what a play button resumes. Each goes through the core as a play intent from the session.
 */
internal class SessionStarts(
    private val core: Core,
    private val library: Library,
    private val search: VoiceSearch,
    private val history: ListeningHistory,
    private val artwork: ArtworkAddresses,
    private val clock: Clock,
) {

    /**
     * [asked] as the player takes it. The app's own screens send the stream URL with the item, whose play intent the core
     * has handed on. A car sends only an id, and a voice request only its words ([SessionRequest]).
     */
    suspend fun item(asked: MediaItem): MediaItem = if (asked.localConfiguration != null) {
        asked
    } else {
        when (val request = sessionRequest(mediaId = asked.mediaId, searchQuery = asked.requestMetadata.searchQuery)) {
            SessionRequest.Resume -> resume().mediaItems.single()
            is SessionRequest.Id -> handOn(request.id) { library.playable(request.id) }.item.toMediaItem(artwork)
            is SessionRequest.Words -> handOn(request.query) { search.best(request.query)?.let { library.playable(it) } }.item.toMediaItem(artwork)
        }
    }

    /**
     * What a player loads for [asked], where the phone, the widget and a car all start an item, so all three resume by
     * one rule. A start index and position a controller names are obeyed.
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun items(asked: MediaSession.MediaItemsWithStartPosition): MediaSession.MediaItemsWithStartPosition {
        // A voice request with no words starts where the listener was, which only the resumption itself says.
        if (asked.mediaItems.singleOrNull()?.let(::isResumption) == true) return resume()
        val items = asked.mediaItems.map { item(it) }
        // Asked for, so it is back in Continue listening if it was removed. HistoryWriter hears a press of play, but not
        // this: another item chosen while one plays.
        items.singleOrNull()?.let { history.putBack(it.mediaId) }
        // Only an item asked for from its own start.
        val resumed = items.singleOrNull()?.takeIf { asked.startIndex == C.INDEX_UNSET }?.let { startOf(it) }
        return if (resumed == null) {
            MediaSession.MediaItemsWithStartPosition(items, asked.startIndex, asked.startPositionMs)
        } else {
            MediaSession.MediaItemsWithStartPosition(items, 0, resumed.inWholeMilliseconds)
        }
    }

    /**
     * Loads on [player] what the words [query] name, or what was played last with none, and plays it. With nothing to
     * play, IOException, and [player] is left as it is.
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun play(player: Player, query: String?) {
        val words = MediaItem.RequestMetadata.Builder().setSearchQuery(query).build()
        val asked = MediaItem.Builder().setRequestMetadata(words).build()
        val start = items(MediaSession.MediaItemsWithStartPosition(listOf(asked), C.INDEX_UNSET, C.TIME_UNSET))
        if (start.startIndex == C.INDEX_UNSET) {
            player.setMediaItems(start.mediaItems, true)
        } else {
            player.setMediaItems(start.mediaItems, start.startIndex, start.startPositionMs)
        }
        player.prepare()
        player.play()
    }

    /** What was played last, from where the listener was. IOException with nothing to play. */
    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun resume(): MediaSession.MediaItemsWithStartPosition {
        val kept = history.resumable()
        val picked = handOn("what was played last") { resumed(kept, clock.now(), library::playable) }
        val item = picked.item.toMediaItem(artwork)
        return MediaSession.MediaItemsWithStartPosition(listOf(item), 0, startOf(item)?.inWholeMilliseconds ?: C.TIME_UNSET)
    }

    /** What [resume] would play, from this device alone: the network may not be up yet. IOException with nothing to resume. */
    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun offered(): MediaSession.MediaItemsWithStartPosition {
        val card = history.resumable().card(clock.now()) ?: throw IOException("Nothing to resume")
        return MediaSession.MediaItemsWithStartPosition(listOf(card.toMediaItem(artwork)), 0, C.TIME_UNSET)
    }

    /** Whether [asked] is a voice request with no words, which [resume] answers, where the listener was included. */
    private fun isResumption(asked: MediaItem): Boolean = asked.localConfiguration == null && sessionRequest(mediaId = asked.mediaId, searchQuery = asked.requestMetadata.searchQuery) == SessionRequest.Resume

    /** Where [item] starts by the listening history's rule, or null for its own start. */
    private suspend fun startOf(item: MediaItem): Duration? {
        // Null when the history cannot be read: the item plays from its start rather than not at all.
        @Suppress("NullForError")
        val entry = try {
            history.entry(item.mediaId)
        } catch (_: IOException) {
            // The history could not be read: the item plays from its start rather than not at all.
            null
        }
        return resumeAt(core.state.value.isLive(item), entry)
    }

    /**
     * The item [find] looks up, [named] in a failure, for a play intent from the session, which needs no screen and no
     * controller: handed on by the core, its facts in the core's state before the player loads it. Fails with an
     * IOException when there is nothing to play, or a newer intent, or audio the app started, won while it was looked up.
     */
    private suspend fun handOn(named: String, find: suspend () -> Picked?): Picked {
        val sequence = core.play(PlayFrom.Session)
        val found = try {
            find()
        } catch (failure: IOException) {
            core.post(PlayEvent.Resolved(sequence, picked = null))
            throw failure
        }
        val handedOn = core.after(PlayEvent.Resolved(sequence, found)).intents.handedOn == sequence
        val item = found ?: throw IOException("Nothing to play for $named")
        if (!handedOn) throw IOException("A newer play intent won over $named")
        return item
    }
}

/** What a controller's item without a stream asks to play. */
internal sealed interface SessionRequest {
    /** A voice request with no words: what was played last. */
    data object Resume : SessionRequest

    data class Id(val id: String) : SessionRequest

    data class Words(val query: String) : SessionRequest
}

/** What an item with the id [mediaId], empty when it names none, and the spoken words [searchQuery] asks for. */
internal fun sessionRequest(mediaId: String, searchQuery: String?): SessionRequest = when {
    !searchQuery.isNullOrBlank() -> SessionRequest.Words(searchQuery)
    mediaId.isEmpty() -> SessionRequest.Resume
    else -> SessionRequest.Id(mediaId)
}
