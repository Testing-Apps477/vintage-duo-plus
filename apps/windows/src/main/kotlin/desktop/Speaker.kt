package desktop

import com.khumam.gbaduo.emu.NativeCore
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine

/**
 * The game's sound. The queue is kept near [TARGET_FRAMES] by nudging the rate the core makes samples at, so the game
 * keeps its own time and the speaker neither runs dry nor falls behind. Emu thread only.
 */
class Speaker {
    private val line: SourceDataLine? = runCatching {
        AudioSystem.getSourceDataLine(FORMAT).apply { open(FORMAT, BUFFER_FRAMES * 4); start() }
    }.onFailure { System.err.println("No sound: $it") }.getOrNull()

    private val samples = ShortArray(8192)
    private val bytes = ByteArray(samples.size * 2)
    var volume = 1f
    /** How much longer than its own time each frame gets (ScreenStep): its sound lasts as long. */
    var stretch = 1.0

    init {
        NativeCore.setAudioRate(RATE.toDouble())
        line?.let(::fill)
    }

    /** Takes the sound of the frame just run; [play] false throws it away (fast-forward). */
    fun pump(play: Boolean) {
        while (true) {
            val frames = NativeCore.audio(samples)
            if (frames <= 0) return
            val out = line ?: continue
            if (!play) continue
            for (i in 0 until frames * 2) {
                val s = (samples[i] * volume).toInt()
                bytes[i * 2] = s.toByte()
                bytes[i * 2 + 1] = (s shr 8).toByte()
            }
            val queued = BUFFER_FRAMES - out.available() / 4
            // Ran dry (a long stall): put the slack back at once. The rate alone takes many seconds to, and until then every
            // uneven frame would crackle too.
            if (queued <= 0) fill(out)
            // Never wait here: what doesn't fit is dropped.
            out.write(bytes, 0, minOf(frames * 4, out.available() / 4 * 4))
            val error = ((TARGET_FRAMES - queued).toDouble() / TARGET_FRAMES).coerceIn(-1.0, 1.0)
            NativeCore.setAudioRate(RATE * stretch * (1 + error * MAX_NUDGE))
            if (frames * 2 < samples.size) return
        }
    }

    private fun fill(out: SourceDataLine) { out.write(ByteArray(TARGET_FRAMES * 4), 0, minOf(TARGET_FRAMES * 4, out.available() / 4 * 4)) }

    fun pause() { line?.stop() }
    fun resume() { line?.start() }
    fun close() { line?.stop(); line?.close() }

    private companion object {
        const val RATE = 48_000
        const val BUFFER_FRAMES = 9_600
        const val TARGET_FRAMES = 2_880 // 60 ms
        const val MAX_NUDGE = 0.005
        val FORMAT = AudioFormat(RATE.toFloat(), 16, 2, true, false)
    }
}
