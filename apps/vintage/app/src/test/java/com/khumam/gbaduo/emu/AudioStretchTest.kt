package com.khumam.gbaduo.emu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class AudioStretchTest {

    /** [seconds] of a 440 Hz stereo tone at 32768 Hz, fed in per-frame chunks the way the core produces them. */
    private fun run(speed: Int, seconds: Int): ShortArray {
        val stretch = AudioStretch()
        val perChunk = 547 * speed
        val out = ArrayList<Short>()
        val chunk = ShortArray(perChunk * 2)
        val scratch = ShortArray(4096)
        var t = 0
        repeat(60 * seconds) {
            for (i in 0 until perChunk) {
                val v = (sin(2 * PI * 440 * t++ / 32768.0) * 12000).toInt().toShort()
                chunk[i * 2] = v; chunk[i * 2 + 1] = v
            }
            val n = stretch.process(chunk, perChunk, speed.toDouble(), scratch)
            for (i in 0 until n * 2) out.add(scratch[i])
        }
        return out.toShort()
    }

    private fun List<Short>.toShort() = ShortArray(size) { this[it] }

    @Test fun keepsAboutOneOverSpeedOfTheInput() {
        val frames = run(speed = 4, seconds = 4).size / 2
        // The core made 4 s * 4 of audio per 4 s of wall time; roughly 4 s of it should come out.
        assertEquals(4 * 32768.0, frames.toDouble(), 32768 * 0.15)
    }

    @Test fun staysInRangeAndIsNotSilent() {
        val out = run(speed = 3, seconds = 2)
        val peak = out.maxOf { abs(it.toInt()) }
        assertTrue("peak $peak", peak in 6000..13000)
    }

    /** A chord at 48 kHz with the game at [speed], stretched the way the game speed setting does it ([search]). */
    private fun chord(speed: Double, search: Int, notes: List<Double>, seconds: Int = 4): DoubleArray {
        val stretch = AudioStretch(search)
        val per = 800
        val chunk = ShortArray(per * 2)
        val scratch = ShortArray(8192)
        val out = ArrayList<Double>()
        var t = 0
        repeat((60 * seconds * speed).toInt()) {
            for (i in 0 until per) {
                val v = (notes.sumOf { sin(2 * PI * it * t / 48000.0) } * 6000).toInt().toShort()
                chunk[i * 2] = v; chunk[i * 2 + 1] = v; t++
            }
            val n = stretch.process(chunk, per, speed, scratch)
            for (i in 0 until n) out.add(scratch[i * 2].toDouble())
        }
        return out.toDoubleArray()
    }

    /** The share of [out]'s energy further than 24 Hz from every note of [notes]: the wavering a stretch adds. */
    private fun impurity(out: DoubleArray, notes: List<Double>): Double {
        val n = 12000 // a quarter second: one bin is 4 Hz
        var total = 0.0
        var pure = 0.0
        for (from in listOf(9600, 48000, 96000)) {
            val x = DoubleArray(n) { out[from + it] * (0.5 - 0.5 * cos(2 * PI * it / n)) }
            total += x.sumOf { it * it } * n / 2 // Parseval, positive frequencies only
            val bins = notes.flatMap { note -> val mid = Math.round(note * n / 48000).toInt(); mid - 6..mid + 6 }.toSet()
            for (k in bins) {
                var re = 0.0
                var im = 0.0
                for (i in 0 until n) { val w = 2 * PI * k * i / n; re += x[i] * cos(w); im += x[i] * sin(w) }
                pure += re * re + im * im
            }
        }
        return 1 - pure / total
    }

    @Test fun gameSpeedKeepsTheNotesAndTheLength() {
        for (speed in listOf(1.1, 1.3, 1.5, 1.7, 2.0)) for (notes in listOf(listOf(440.0), listOf(82.4), listOf(220.0, 330.0))) {
            val out = chord(speed, AudioStretch.STEADY_SEARCH, notes)
            assertEquals("length at $speed", 4 * 48000.0, out.size.toDouble(), 48000 * 0.05)
            val off = impurity(out, notes)
            assertTrue("$notes at $speed: $off", off < 0.02)
        }
    }

    @Test fun delayCoversWhatIsHeldBack() {
        for (speed in listOf(1.1, 1.5, 2.0)) {
            val stretch = AudioStretch(AudioStretch.STEADY_SEARCH)
            val chunk = ShortArray(1600) { (it % 200 * 50).toShort() }
            val out = ShortArray(8192)
            var made = 0
            for (frame in 1..600) {
                made += stretch.process(chunk, 800, speed, out)
                val short = frame * 800 / speed - made
                assertTrue("$short short at $speed, frame $frame", short <= stretch.delay(speed) + 1)
            }
        }
    }
}
