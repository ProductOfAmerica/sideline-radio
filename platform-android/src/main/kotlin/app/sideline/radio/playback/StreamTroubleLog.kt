package app.sideline.radio.playback

import androidx.media3.common.PlaybackException
import app.sideline.radio.core.StreamTrouble
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.ComparableTimeMark

/** Failures of the phone's own audio output, which neither the connection nor the station is to blame for. */
private val AUDIO_OUTPUT = setOf(
    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
)

/**
 * Why playback stops for good on an error of [errorCode], or null when neither the connection nor the station is at
 * fault. The player reports ten minutes of buffering with nothing arriving as a timeout. A replay or an episode has
 * no station to blame.
 */
internal fun stoppedBy(errorCode: Int, offline: Boolean, isLive: Boolean): StreamTrouble? = when {
    errorCode in AUDIO_OUTPUT -> null
    errorCode != PlaybackException.ERROR_CODE_TIMEOUT && !mayHealOnRestart(errorCode, isLive) -> null
    offline -> StreamTrouble.NoInternet
    isLive -> StreamTrouble.StationUnreachable
    else -> null
}

/**
 * What [trouble] the screens are told of while a stream that failed is being brought back: none for a rebuffer with no
 * failed load, nor for a first connect that fails with the phone online. Called from the playback and the main thread.
 */
internal class StreamTroubleLog {

    private val told = MutableStateFlow<StreamTrouble?>(null)
    val trouble: StateFlow<StreamTrouble?> = told.asStateFlow()

    private var mediaId: String? = null
    private var heard = false
    private var failedAt: ComparableTimeMark? = null

    /** The player was given the item of [id], or nothing. The same one again, as a reconnect sets it, changes nothing. */
    @Synchronized
    fun itemSet(id: String?) {
        if (id == mediaId) return
        mediaId = id
        heard = false
        clear()
    }

    /** A load failed or the stream dropped at [now], with the phone [offline] or not. */
    @Synchronized
    fun failed(offline: Boolean, now: ComparableTimeMark) {
        failedAt = now
        told.value = when {
            offline -> StreamTrouble.NoInternet
            heard -> StreamTrouble.Dropped
            else -> null
        }
    }

    /** Audio is coming out: whatever failed has healed. */
    @Synchronized
    fun playing() {
        heard = true
        clear()
    }

    /**
     * Audio stopped coming out at [now]. A failure from long before, healed while the buffer played on, is not why:
     * while a stream is really down, failures come less than [ReconnectTracker.LAPSE] apart.
     */
    @Synchronized
    fun waiting(now: ComparableTimeMark) {
        val last = failedAt ?: return
        if (now - last >= ReconnectTracker.LAPSE) clear()
    }

    /** A part of the stream arrived, or the listener acted: what failed before is over. */
    @Synchronized
    fun clear() {
        failedAt = null
        told.value = null
    }
}
