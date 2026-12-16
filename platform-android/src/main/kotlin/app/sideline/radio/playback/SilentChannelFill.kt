package app.sideline.radio.playback

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** How often the two channels' levels are compared. */
private val WINDOW: Duration = 100.milliseconds

/** How long one channel must sound alone before it is copied into the other. */
private val HOLD: Duration = 2.seconds

/** How long the copy takes to fade in or out, so a fill starts and ends without a click. */
private val RAMP: Duration = 50.milliseconds

// A choice, not a standard: the gap at which channel_check.py (tools/) calls a stream one-sided.
private const val ONE_SIDED_GAP_DB = 20.0

// Below the one-sided gap, so a channel that hovers near it neither starts nor stops a fill on each window.
private const val RELEASE_GAP_DB = 10.0

// Quieter than this, a window is a pause, which says nothing about the channels.
private const val JUDGED_FROM_DBFS = -50.0

private const val FULL_SCALE = 32_768.0

// A tenfold ratio of power is 10 dB.
private const val TENFOLD_POWER_DB = 10.0

private val ONE_SIDED_GAP: Double = powerRatio(ONE_SIDED_GAP_DB)
private val RELEASE_GAP: Double = powerRatio(RELEASE_GAP_DB)
private val JUDGED_FROM: Double = FULL_SCALE * FULL_SCALE * powerRatio(JUDGED_FROM_DBFS)

/** One side of interleaved stereo. */
internal enum class StereoChannel {
    Left,
    Right,
    ;

    val other: StereoChannel get() = if (this == Left) Right else Left

    /** Of a pair of values, one per channel, the one that belongs to this channel. */
    fun of(left: Double, right: Double): Double = if (this == Left) left else right
}

/**
 * Copies one channel of interleaved 16-bit stereo into the other while the other is silent, so a stream that carries
 * its sound on one side only plays in both ears. Stereo with sound on both sides passes through unchanged.
 *
 * A channel counts as silent once it has stayed [ONE_SIDED_GAP_DB] or more below the other for [HOLD]; the copy fades
 * in over [RAMP], and fades out as soon as the silent channel comes within [RELEASE_GAP_DB] of the other. Windows
 * quieter than [JUDGED_FROM_DBFS] on both sides change nothing. The state carries over from one call to the next,
 * across a seek or a new stream, so a one-sided stream is not heard in one ear again after each reconnect.
 *
 * Not thread-safe: one audio thread calls [process].
 */
internal class SilentChannelFill {

    // The window being measured: each channel's sum of squared samples over windowFrames frames.
    private var leftEnergy = 0.0
    private var rightEnergy = 0.0
    private var windowFrames = 0

    /** The channel that has sounded alone in the latest windows, and for how long; null when neither has. */
    private var alone: StereoChannel? = null
    private var aloneFor = Duration.ZERO

    /** The channel copied into the other; null while the stereo plays as it is. */
    private var copiedFrom: StereoChannel? = null

    /** The channel [gain] blends into the other: [copiedFrom], or the one it was while the copy fades out. */
    private var blendSource = StereoChannel.Left

    /** How much of [blendSource] replaces the other channel: 0 leaves it as it is, 1 replaces it whole. */
    private var gain = 0.0

    /** Processes the first [frames] frames of [samples], interleaved left then right, in place, at [sampleRate] Hz. */
    fun process(samples: ShortArray, frames: Int, sampleRate: Int) {
        val pace = Pace(sampleRate)
        for (frame in 0 until frames) processFrame(samples, frame * 2, pace)
    }

    private fun processFrame(samples: ShortArray, at: Int, pace: Pace) {
        val left = samples[at]
        val right = samples[at + 1]
        measure(left = left.toDouble(), right = right.toDouble(), pace = pace)
        stepGain(pace.rampStep)
        if (gain == 0.0) return
        if (blendSource == StereoChannel.Left) {
            samples[at + 1] = blend(own = right, copied = left)
        } else {
            samples[at] = blend(own = left, copied = right)
        }
    }

    private fun measure(left: Double, right: Double, pace: Pace) {
        leftEnergy += left * left
        rightEnergy += right * right
        windowFrames++
        if (windowFrames < pace.windowFrames) return
        judge(left = leftEnergy / windowFrames, right = rightEnergy / windowFrames)
        leftEnergy = 0.0
        rightEnergy = 0.0
        windowFrames = 0
    }

    /** Decides from one window's mean squares, [left] and [right], which channel, if any, is copied. */
    private fun judge(left: Double, right: Double) {
        val loud = maxOf(left, right)
        if (loud < JUDGED_FROM) return
        copiedFrom?.let { from -> if (from.other.of(left, right) * RELEASE_GAP >= from.of(left, right)) copiedFrom = null }
        if (loud < ONE_SIDED_GAP * minOf(left, right)) {
            alone = null
            aloneFor = Duration.ZERO
            return
        }
        val louder = if (left >= right) StereoChannel.Left else StereoChannel.Right
        aloneFor = if (alone == louder) minOf(aloneFor + WINDOW, HOLD) else WINDOW
        alone = louder
        if (aloneFor >= HOLD) copiedFrom = louder
    }

    /** Moves [gain] one frame toward what [copiedFrom] asks, switching [blendSource] only once the old copy is out. */
    private fun stepGain(step: Double) {
        val from = copiedFrom
        if (gain == 0.0 && from != null) blendSource = from
        gain = if (from == blendSource) minOf(1.0, gain + step) else maxOf(0.0, gain - step)
    }

    private fun blend(own: Short, copied: Short): Short = (own * (1 - gain) + copied * gain).roundToInt().toShort()

    /** The fill's times in frames at one sample rate. */
    private class Pace(sampleRate: Int) {
        val windowFrames: Int = WINDOW.frames(sampleRate)
        val rampStep: Double = 1.0 / RAMP.frames(sampleRate)
    }
}

private fun powerRatio(decibels: Double): Double = 10.0.pow(decibels / TENFOLD_POWER_DB)

private fun Duration.frames(sampleRate: Int): Int = maxOf(1, (this / 1.seconds * sampleRate).roundToInt())
