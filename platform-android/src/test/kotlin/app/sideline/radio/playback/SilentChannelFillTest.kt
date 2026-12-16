@file:OptIn(UnstableApi::class)

package app.sideline.radio.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val SAMPLE_RATE_HZ = 48_000

// An MP3 frame's samples: buffers this long cross the fill's 100 ms windows at varying points.
private const val DECODER_FRAMES = 1152

private val COMMENTARY: (Int) -> Short = { frame -> tone(frame, frequencyHz = 440.0, amplitude = 10_000) }
private val CROWD: (Int) -> Short = { frame -> tone(frame, frequencyHz = 660.0, amplitude = 8_000) }
private val SILENCE: (Int) -> Short = { 0 }

class SilentChannelFillTest {

    @Test
    fun `stereo with sound on both sides passes through unchanged`() {
        val played = Stream().play(10.seconds, left = COMMENTARY, right = CROWD)

        assertArrayEquals(played.leftIn, played.leftOut)
        assertArrayEquals(played.rightIn, played.rightOut)
    }

    @Test
    fun `a channel silent for two seconds is filled from the other`() {
        val stream = Stream()
        val waiting = stream.play(1900.milliseconds, left = COMMENTARY, right = SILENCE)
        val filled = stream.play(1.seconds, left = COMMENTARY, right = SILENCE).after(200.milliseconds)

        assertArrayEquals(waiting.rightIn, waiting.rightOut)
        assertArrayEquals(filled.leftIn, filled.rightOut)
        assertArrayEquals(filled.leftIn, filled.leftOut)
    }

    @Test
    fun `the fill stops as soon as the silent channel carries sound again`() {
        val stream = Stream()
        stream.play(3.seconds, left = COMMENTARY, right = SILENCE)
        val both = stream.play(2.seconds, left = COMMENTARY, right = CROWD).after(200.milliseconds)

        assertArrayEquals(both.rightIn, both.rightOut)
        assertArrayEquals(both.leftIn, both.leftOut)
    }

    @Test
    fun `a pause does not undo a fill`() {
        val stream = Stream()
        stream.play(3.seconds, left = COMMENTARY, right = SILENCE)
        stream.play(1.seconds, left = SILENCE, right = SILENCE)
        val resumed = stream.play(500.milliseconds, left = COMMENTARY, right = SILENCE)

        assertArrayEquals(resumed.leftIn, resumed.rightOut)
    }

    @Test
    fun `when the sound moves to the other side, the fill follows it`() {
        val stream = Stream()
        stream.play(3.seconds, left = COMMENTARY, right = SILENCE)
        val moved = stream.play(3.seconds, left = SILENCE, right = COMMENTARY)
        val released = moved.between(start = 200.milliseconds, end = 1900.milliseconds)
        val refilled = moved.after(2100.milliseconds)

        assertArrayEquals(released.rightIn, released.rightOut)
        assertArrayEquals(released.leftIn, released.leftOut)
        assertArrayEquals(refilled.rightIn, refilled.leftOut)
        assertArrayEquals(refilled.rightIn, refilled.rightOut)
    }

    @Test
    fun `the processor fills 16-bit stereo through the sink's native-order buffers`() {
        val processor = SilentChannelFillProcessor()
        processor.configure(AudioFormat(SAMPLE_RATE_HZ, 2, C.ENCODING_PCM_16BIT))
        processor.flush(StreamMetadata.DEFAULT)
        val frames = frames(3.seconds)
        val input = ShortArray(frames * 2) { sample -> if (sample % 2 == 0) COMMENTARY(sample / 2) else 0 }
        val output = ShortArray(input.size)
        for (start in 0 until frames step DECODER_FRAMES) {
            val count = minOf(DECODER_FRAMES, frames - start) * 2
            val buffer = ByteBuffer.allocateDirect(count * Short.SIZE_BYTES).order(ByteOrder.nativeOrder())
            buffer.asShortBuffer().put(input, start * 2, count)
            processor.queueInput(buffer)
            processor.output.order(ByteOrder.nativeOrder()).asShortBuffer().get(output, start * 2, count)
        }

        val late = frames(2100.milliseconds) until frames
        val leftIn = input.channel(StereoChannel.Left).sliceArray(late)
        assertArrayEquals(leftIn, output.channel(StereoChannel.Right).sliceArray(late))
        assertArrayEquals(leftIn, output.channel(StereoChannel.Left).sliceArray(late))
    }

    @Test
    fun `the processor leaves mono and float audio alone`() {
        assertFalse(SilentChannelFillProcessor().apply { configure(AudioFormat(SAMPLE_RATE_HZ, 1, C.ENCODING_PCM_16BIT)) }.isActive)
        assertFalse(SilentChannelFillProcessor().apply { configure(AudioFormat(SAMPLE_RATE_HZ, 2, C.ENCODING_PCM_FLOAT)) }.isActive)
        assertTrue(SilentChannelFillProcessor().apply { configure(AudioFormat(SAMPLE_RATE_HZ, 2, C.ENCODING_PCM_16BIT)) }.isActive)
    }
}

/** A stream played through one [SilentChannelFill], one stretch after another, in decoder-sized buffers. */
private class Stream {
    private val fill = SilentChannelFill()
    private var played = 0

    /** [length] of [left] and [right], each a sample by the frame's number since the stream began. */
    fun play(length: Duration, left: (Int) -> Short, right: (Int) -> Short): Played {
        val frames = frames(length)
        val leftIn = ShortArray(frames) { frame -> left(played + frame) }
        val rightIn = ShortArray(frames) { frame -> right(played + frame) }
        val samples = ShortArray(frames * 2) { sample -> if (sample % 2 == 0) leftIn[sample / 2] else rightIn[sample / 2] }
        for (start in 0 until frames step DECODER_FRAMES) {
            val chunk = samples.copyOfRange(fromIndex = start * 2, toIndex = minOf(frames, start + DECODER_FRAMES) * 2)
            fill.process(chunk, frames = chunk.size / 2, sampleRate = SAMPLE_RATE_HZ)
            chunk.copyInto(samples, destinationOffset = start * 2)
        }
        played += frames
        return Played(leftIn = leftIn, rightIn = rightIn, leftOut = samples.channel(StereoChannel.Left), rightOut = samples.channel(StereoChannel.Right))
    }
}

/** One stretch of a [Stream]: each channel as it went in and as it came out. */
private class Played(val leftIn: ShortArray, val rightIn: ShortArray, val leftOut: ShortArray, val rightOut: ShortArray) {
    fun after(start: Duration): Played = between(start = start, end = null)

    fun between(start: Duration, end: Duration?): Played {
        val range = frames(start) until (end?.let(::frames) ?: leftIn.size)
        return Played(
            leftIn = leftIn.sliceArray(range),
            rightIn = rightIn.sliceArray(range),
            leftOut = leftOut.sliceArray(range),
            rightOut = rightOut.sliceArray(range),
        )
    }
}

/** Sample [frame] of a sine at [frequencyHz] whose peak is [amplitude]. */
private fun tone(frame: Int, frequencyHz: Double, amplitude: Int): Short = (amplitude * sin(2 * PI * frequencyHz * frame / SAMPLE_RATE_HZ)).roundToInt().toShort()

private fun frames(length: Duration): Int = (length.inWholeMicroseconds * SAMPLE_RATE_HZ / 1_000_000).toInt()

/** One channel of these interleaved stereo samples. */
private fun ShortArray.channel(channel: StereoChannel): ShortArray = ShortArray(size / 2) { frame -> this[frame * 2 + channel.ordinal] }
