package com.khumam.gbaduo.emu

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Plays audio that was produced [speed] times too fast (whole or not) at normal pitch: overlapping Hann-windowed grains are read
 * from the input every `speed * HOP` frames and laid down every `HOP` frames, so about 1/speed of it is kept.
 * Streaming: feed whatever the core produced, take whatever is ready. Interleaved stereo PCM16.
 *
 * With [search] frames of look-ahead each grain starts where its wave best carries on from the grain before (WSOLA),
 * so notes don't waver: for a speed that is on all the time. 0 lays the grains where they fall, which will do for
 * fast-forward.
 */
class AudioStretch(private val search: Int = 0) {
    /** What followed the last grain's first half in the input (left + right): the next grain should look like it. */
    private val follow = FloatArray(HOP)
    private var input = ShortArray(WINDOW * 2 * 8)
    private var inputFrames = 0
    private val overlap = FloatArray(WINDOW * 2)
    private var started = false
    private var pendingSkip = 0

    private val window = FloatArray(WINDOW) { (0.5 - 0.5 * cos(2 * PI * (it + 0.5) / WINDOW)).toFloat() }

    fun reset() {
        inputFrames = 0
        overlap.fill(0f)
        started = false
        pendingSkip = 0
    }

    /** How many frames it plays short of what it was given (in played time, at [speed]) while it fills after a [reset]. */
    fun delay(speed: Double): Int = ((WINDOW + search) / speed).toInt() + HOP

    /** Adds [frames] frames of [samples]; returns how many frames were written to [out] (at most its capacity). */
    fun process(samples: ShortArray, frames: Int, speed: Double, out: ShortArray): Int {
        // Input the last grain's step jumped past before it had arrived.
        val skipped = minOf(pendingSkip, frames)
        pendingSkip -= skipped
        val fresh = frames - skipped
        if (input.size < (inputFrames + fresh) * 2) input = input.copyOf((inputFrames + fresh) * 2 + WINDOW * 2)
        System.arraycopy(samples, skipped * 2, input, inputFrames * 2, fresh * 2)
        inputFrames += fresh

        val step = Math.round(speed * HOP).toInt().coerceAtLeast(1)
        var consumed = 0
        var produced = 0
        while (inputFrames - consumed >= WINDOW + search && (produced + HOP) * 2 <= out.size) {
            val start = consumed + if (search > 0 && started) bestOffset(consumed) else 0
            if (search > 0) for (i in 0 until HOP) follow[i] = mono(start + HOP + i)
            val base = start * 2
            for (i in 0 until WINDOW) {
                overlap[i * 2] += input[base + i * 2] * window[i]
                overlap[i * 2 + 1] += input[base + i * 2 + 1] * window[i]
            }
            // The first grain has nothing before it to fade in over, so it is not played until the next one lands on it.
            if (started) {
                for (i in 0 until HOP * 2) out[produced * 2 + i] = overlap[i].toInt().coerceIn(-32768, 32767).toShort()
                produced += HOP
            }
            started = true
            System.arraycopy(overlap, HOP * 2, overlap, 0, (WINDOW - HOP) * 2)
            overlap.fill(0f, (WINDOW - HOP) * 2, WINDOW * 2)
            consumed += step
        }
        if (consumed > 0) {
            pendingSkip += (consumed - inputFrames).coerceAtLeast(0)
            val kept = (inputFrames - consumed).coerceAtLeast(0)
            if (kept > 0) System.arraycopy(input, consumed * 2, input, 0, kept * 2)
            inputFrames = kept
        }
        return produced
    }

    private fun mono(frame: Int): Float = (input[frame * 2] + input[frame * 2 + 1]).toFloat()

    /** How far past [from] (0 until [search]) the input looks most like [follow]: every 4th place, then around the best. */
    private fun bestOffset(from: Int): Int {
        var best = 0
        var bestScore = Float.NEGATIVE_INFINITY
        fun look(offset: Int) {
            val score = likeness(from + offset)
            if (score > bestScore) { bestScore = score; best = offset }
        }
        for (offset in 0 until search step COARSE) look(offset)
        val around = best
        for (offset in maxOf(0, around - COARSE + 1)..minOf(search - 1, around + COARSE - 1)) look(offset)
        return best
    }

    /** Normalised correlation of the input at [frame] with [follow], on every [COARSE]th sample. */
    private fun likeness(frame: Int): Float {
        var product = 0f
        var energy = 1f
        for (i in 0 until HOP step COARSE) {
            val v = mono(frame + i)
            product += v * follow[i]
            energy += v * v
        }
        return product / sqrt(energy)
    }

    companion object {
        private const val COARSE = 4

        /** Look-ahead for a speed that stays on: a whole wave of a 63 Hz bass note at 48 kHz. */
        const val STEADY_SEARCH = 768
        const val WINDOW = 1024
        const val HOP = WINDOW / 2
    }
}
