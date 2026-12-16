@file:OptIn(UnstableApi::class)

package app.sideline.radio.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val STEREO_CHANNELS = 2

/**
 * [SilentChannelFill] as a step of the player's audio sink. Active for 16-bit stereo, which is what the sink hands its
 * processors; it skips them altogether when float output is on, which this app leaves off. Any other format passes
 * through untouched.
 */
internal class SilentChannelFillProcessor : BaseAudioProcessor() {

    private val fill = SilentChannelFill()

    /** Reused from one buffer to the next, grown to the largest seen. */
    private var samples = ShortArray(0)

    override fun queueInput(inputBuffer: ByteBuffer) {
        // The sink's PCM is in native byte order, and a slice starts out big-endian.
        val input = inputBuffer.slice().order(ByteOrder.nativeOrder()).asShortBuffer()
        val count = input.remaining()
        if (samples.size < count) samples = ShortArray(count)
        input.get(samples, 0, count)
        inputBuffer.position(inputBuffer.limit())
        fill.process(samples, frames = count / STEREO_CHANNELS, sampleRate = inputAudioFormat.sampleRate)
        val output = replaceOutputBuffer(count * Short.SIZE_BYTES)
        output.asShortBuffer().put(samples, 0, count)
        output.position(count * Short.SIZE_BYTES)
        output.flip()
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val handled = inputAudioFormat.channelCount == STEREO_CHANNELS && inputAudioFormat.encoding == C.ENCODING_PCM_16BIT
        return if (handled) inputAudioFormat else AudioFormat.NOT_SET
    }
}
