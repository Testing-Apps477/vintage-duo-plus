package com.khumam.gbaduo.achievements

import android.content.Context
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Settings > RetroAchievements > Set complete sound: plays as the big popup for a finished set or
 * subset appears. On by default with a built-in brass fanfare ("Royal brass"), at full game volume.
 */
object SetCompleteSound : PickedSound(
    "set_complete_sound", "set_complete_sound_uri", "set_complete_sound_name", "set_complete_sound_volume", 10_000L,
) {
    override val defaultVolume = 100

    fun playForSetComplete(context: Context) = playIfOn(context)

    override fun builtInSamples(sampleRate: Int) = fanfareSamples(sampleRate)

    private fun midi(note: Int) = 440.0 * 2.0.pow((note - 69) / 12.0)

    /**
     * The built-in fanfare: a horn call (three quick G4s, C5, B4) that lands on a held C major chord
     * over a low C, with a short echo for space. About 3.4 s, original to the app.
     */
    fun fanfareSamples(sampleRate: Int): ShortArray {
        val length = (sampleRate * 3.4).toInt()
        val mix = DoubleArray(length)
        // start, note, length, decay rate, gain
        val notes = listOf(
            Note(0.00, 67, 0.24, 4.0, 0.5), Note(0.15, 67, 0.24, 4.0, 0.5), Note(0.30, 67, 0.24, 4.0, 0.5),
            Note(0.45, 72, 0.60, 4.0, 0.5), Note(0.95, 71, 0.28, 4.0, 0.5), Note(1.13, 72, 2.10, 1.2, 0.5),
            Note(1.13, 60, 2.00, 1.4, 0.25), Note(1.13, 64, 2.00, 1.4, 0.25), Note(1.13, 67, 2.00, 1.4, 0.25),
            Note(1.13, 48, 2.00, 1.4, 0.3),
        )
        for (n in notes) {
            val from = (n.start * sampleRate).toInt()
            val freq = midi(n.note)
            val count = min((n.seconds * sampleRate).toInt(), length - from)
            for (k in 0 until count) {
                val t = k.toDouble() / sampleRate
                val phase = 2 * PI * freq * t
                // Brass: many harmonics, gently falling off.
                var tone = 0.0
                for (h in 1..8) tone += sin(h * phase) * 0.9.pow(h) / h.toDouble().pow(0.6)
                val envelope = min(1.0, t / 0.03) * exp(-t * n.decay)
                mix[from + k] += tone * 0.5 * envelope * n.gain
            }
        }
        // Two quiet echoes, 110 ms apart.
        val delay = (sampleRate * 0.11).toInt()
        val dry = mix.copyOf()
        for (i in delay until length) mix[i] += dry[i - delay] * 0.25
        for (i in 2 * delay until length) mix[i] += dry[i - 2 * delay] * 0.1
        // Fade the last 250 ms to silence so the tail never clicks.
        val fade = (sampleRate * 0.25).toInt()
        for (i in length - fade until length) mix[i] *= (length - i).toDouble() / fade
        val peak = mix.maxOf { abs(it) }.takeIf { it > 0 } ?: 1.0
        val gain = 0.9 * Short.MAX_VALUE / peak
        return ShortArray(length) { (mix[it] * gain).toInt().toShort() }
    }

    private class Note(val start: Double, val note: Int, val seconds: Double, val decay: Double, val gain: Double)
}
