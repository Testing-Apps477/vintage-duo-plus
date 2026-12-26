package com.khumam.gbaduo.emu

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack

/**
 * Streams interleaved stereo PCM16 from the core to the speaker. Call [pump] once per emulated frame.
 *
 * Latency is kept low and steady:
 * - the core's audio comes out at the speaker's own rate (no resampling in the mixer; the low-latency path but on the DS);
 * - a small rate control nudges that rate by at most [MAX_DRIFT] so the speaker's buffer stays near [TARGET_MS].
 *   The game is paced by the system clock and the speaker by its own; without this the buffer drifts until it is
 *   full (the sound lags the picture by the whole buffer) or empty (crackles). 0.5% is far below what an ear hears.
 */
class AudioOut(
    /**
     * The DS's way: a normal (not low-latency) track that is never waited on, the speaker's own resampler for the rate
     * control, and the slack a stall added given back over time. The N64 and PSP too: their frames are as heavy and uneven (the
     * picture is read back from the GPU every frame), and on the low-latency track its sound cut out every few
     * seconds. The other consoles keep their tuned path.
     */
    private val dsMode: Boolean = Console.current == Console.NDS || Console.current.drawnByGpu,
) {
    /** What the core is asked to produce (NativeCore.setAudioRate), in frames a second. */
    val sampleRate: Int = AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC)
        .takeIf { it in MIN_RATE..MAX_RATE } ?: FALLBACK_RATE

    private val minBufferFrames = AudioTrack.getMinBufferSize(
        sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
    ).coerceAtLeast(0) / 4

    /** Where the rate control starts holding the queued audio: a few frames of slack for an uneven frame. */
    private val baseTargetFrames = maxOf(minBufferFrames, sampleRate * (if (dsMode) DS_TARGET_MS else TARGET_MS) / 1000)

    /**
     * Where the rate control holds the queued audio now. A device that keeps running dry (a slow phone, a long frame)
     * gets more slack, a step at a time up to [maxTargetFrames]; it never shrinks during a session, so a device that
     * doesn't run dry keeps the base latency.
     */
    private var targetFrames = baseTargetFrames

    private val track = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build(),
        )
        // Room above the target so a write never waits in normal play; the rate control keeps it from filling.
        // Not the low-latency mode: its tracks can be a few milliseconds long whatever is asked for, so a DS frame's
        // sound (16.7 ms) didn't fit, every write waited on the speaker and the speaker ran dry between frames.
        // The DS way never waits, so what doesn't fit is cut (a crackle): give it half a second of room. Only the
        // target decides how much is queued, so the room adds no delay.
        .setBufferSizeInBytes(maxOf(minBufferFrames * 2, baseTargetFrames * 3, if (dsMode) sampleRate / 2 else 0) * 4)
        .apply { if (!dsMode) setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY) }
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()
        // A low-latency track may start with a usable size far below what was allocated; the target needs all of it,
        // or writes would wait (and the rate control could never reach its target).
        .also { t -> runCatching { t.setBufferSizeInFrames(t.bufferCapacityInFrames) } }

    /** The most slack [targetFrames] may grow to: two thirds of the track, so a write still never waits. */
    private val maxTargetFrames = maxOf(baseTargetFrames, minOf(track.bufferCapacityInFrames, maxOf(minBufferFrames * 2, baseTargetFrames * 3)) * 2 / 3)
    private var lastUnderruns = 0
    private var lastRaiseNanos = 0L

    /**
     * The N64 core can make more sound than the game's time takes to play (the Tab S9 measured over a fifth more), and
     * the track filled up and cut it: a crackle many times a second. Its sound always goes through the steady
     * stretcher, at the same pitch, at a tempo that follows how much sound the core really makes ([madeRatio], measured
     * every two seconds) plus a small nudge from the queue. It used to play normally until the queue was 120 ms over,
     * then up to 1.5x until it was nearly back: heard as the sound speeding up and settling again, over and over.
     */
    private val catchUp = Console.current == Console.N64
    private var madeRatio = 1.0       // N64: sound made per second of real time, over sound played (1.0: as it should)
    private var madeMeasured = false  // N64: [madeRatio] has had its first whole window
    private var windowStart = 0L      // N64: where this window of the count of sound made started (0: start again)
    private var windowMade = 0L

    private val scratch = ShortArray(8192)
    private val stretch = AudioStretch()
    private val stretched = ShortArray(8192)
    private var lastSpeed = 1

    /** For the game speed setting: it is on all the time, so its grains are lined up (see AudioStretch). */
    private val steadyStretch = AudioStretch(AudioStretch.STEADY_SEARCH)
    private var lastTempo = 1.0

    // Frames handed to the track since [headBase] was taken; queued = written - (head - headBase).
    private var written = 0L
    private var headBase = 0
    private var rate = sampleRate.toDouble()

    /** On the emu thread, after the core is loaded: the core produces at the speaker's rate from here on. */
    fun start() {
        NativeCore.setAudioRate(sampleRate.toDouble())
        track.play()
        restart()
    }

    fun stop() = track.stop()
    fun release() = track.release()

    /** The game paused: hold what is queued instead of letting it play out after the picture stopped. */
    fun pause() = track.pause()

    /**
     * The game resumed: start again from an empty track refilled to the target. Playing on from where it paused threw
     * the written / played count off (the Thor measured 210 ms queued for ~20 s after a resume); the few ms of sound
     * left from before the pause are not worth that.
     */
    fun resume() {
        windowStart = 0L // the pause is not a second in which no sound was made
        restart()
    }

    /** Empties the track and refills it to the target with silence, so playback starts with its slack in place. */
    private fun restart() {
        track.pause()
        track.flush()
        track.play()
        headBase = track.playbackHeadPosition
        written = 0
        prime(targetFrames)
        setRate(sampleRate.toDouble())
        syncUnderruns() // an empty moment while starting or flushing is not a stall
    }

    private fun syncUnderruns() {
        lastUnderruns = runCatching { track.underrunCount }.getOrDefault(lastUnderruns)
    }

    private fun prime(frames: Int) {
        var left = frames
        val silence = ShortArray(minOf(frames, 2048) * 2)
        while (left > 0) {
            val n = minOf(left, silence.size / 2)
            val done = track.write(silence, 0, n * 2, AudioTrack.WRITE_NON_BLOCKING)
            if (done <= 0) break
            written += done / 2
            left -= done / 2
        }
    }

    /** Frames written but not played yet. The head is a 32-bit frame count that wraps; the difference doesn't care. */
    private fun queued(): Long {
        val head = track.playbackHeadPosition
        val played = (head - headBase).toLong().and(0xFFFFFFFFL)
        if (played > written) {
            // The head can't pass what was written; it did (the track reset its position): count from here.
            headBase = head
            written = 0
            return 0
        }
        return written - played
    }

    /**
     * The rate the core's sound should play out at, as if the core produced [value] samples a second. The core always
     * produces at [sampleRate]; the speaker takes them a touch faster or slower instead (the track's own resampler).
     * Retuning the core's resampler nearly every frame clicked on the DS: a crackle on new notes and sound effects. The
     * other consoles' cores resample to [value] themselves (NativeCore.setAudioRate).
     */
    private fun setRate(value: Double) {
        if (value == rate) return
        rate = value
        if (!dsMode) { NativeCore.setAudioRate(value); return }
        val playback = Math.round(sampleRate.toDouble() * sampleRate / value).toInt()
        runCatching { track.playbackRate = playback }
    }

    /**
     * Drains available audio from the core and plays it. While the core runs [speed] times too fast, the audio is
     * stretched back to normal pitch (the music's tempo still follows the game); call it after every emulated frame.
     * [tempo] is the game speed setting (1.0 to 2.0): also stretched back, but played as steadily as normal speed is.
     */
    fun pump(speed: Int = 1, tempo: Double = 1.0) {
        val changed = speed != lastSpeed || tempo != lastTempo
        if (tempo != lastTempo) {
            stretch.reset()
            steadyStretch.reset()
            lastTempo = tempo
        }
        if (changed) windowStart = 0L
        if (speed != lastSpeed) {
            stretch.reset()
            steadyStretch.reset()
            // DS: fast-forward keeps the track at its target too (below), so leaving it plays straight on: no flush, no
            // refill of silence and no count of played frames to rebuild, which put the sound out of step for a while.
            // The others: leaving fast-forward drops the stretched backlog so the sound is back with the picture at once.
            if (!dsMode && lastSpeed > 1 && speed <= 1) restart()
            if (speed > 1) setRate(sampleRate.toDouble())
            lastSpeed = speed
        }
        // The stretcher holds back its first grains: cover them, or the queue would start that much short of its target.
        if (changed && speed <= 1 && tempo > 1.0) prime(steadyStretch.delay(tempo))
        val frames = NativeCore.audio(scratch)
        if (frames <= 0) {
            FrameStats.noAudio()
            return
        }
        FrameStats.made(frames)
        if (speed <= 1) {
            val queuedBefore = queued()
            val underruns = runCatching { track.underrunCount }.getOrDefault(lastUnderruns)
            val ranDry = queuedBefore <= 0 || underruns > lastUnderruns
            lastUnderruns = underruns
            if (ranDry) raiseTarget() else if (dsMode) lowerTarget()
            // Ran dry (a long stall on a slow device): put the slack back, or every later frame would crackle too.
            if (queuedBefore <= 0) prime(targetFrames / 2)
            // DS: never wait on the speaker: the game keeps its own time and the rate control keeps the buffer level.
            var source = scratch
            var count = frames
            if (catchUp || tempo > 1.0) {
                val ratio = if (catchUp) n64Tempo(queuedBefore, frames, tempo) else 1.0
                count = steadyStretch.process(scratch, frames, ratio * tempo, stretched)
                source = stretched
            }
            val writeStart = System.nanoTime()
            val done = if (count <= 0) 0
            else if (dsMode) track.write(source, 0, count * 2, AudioTrack.WRITE_NON_BLOCKING)
            else track.write(source, 0, count * 2)
            FrameStats.audio(queuedBefore, targetFrames, sampleRate, ranDry, System.nanoTime() - writeStart)
            if (done > 0) written += done / 2
            if (done < count * 2) FrameStats.cut(count - maxOf(done, 0) / 2)
            // N64: the tempo keeps the queue level, at the sound's own pitch; a second control on the same queue fought it.
            if (!catchUp) steer()
            return
        }
        val out = stretch.process(scratch, frames, speed * tempo, stretched)
        // Never block the emulator on the speaker while fast-forwarding, and keep no more than the target queued, so
        // the sound is with the picture as soon as fast-forward ends: what doesn't fit is dropped.
        if (out > 0 && (!dsMode || queued() < targetFrames)) {
            val done = track.write(stretched, 0, out * 2, AudioTrack.WRITE_NON_BLOCKING)
            if (done > 0) written += done / 2
        }
    }

    /**
     * N64: the tempo to play the core's sound at (1.0: as made). Mostly [madeRatio], the sound made per second of real
     * time, measured over every two seconds; a nudge of up to 4% from the queue keeps it at its target. It changes slowly,
     * so the music never audibly speeds up and settles.
     */
    private fun n64Tempo(queued: Long, frames: Int, tempo: Double): Double {
        val now = System.nanoTime()
        if (windowStart == 0L) {
            windowStart = now
            windowMade = 0
        } else {
            windowMade += frames
            val elapsed = now - windowStart
            if (elapsed >= (if (madeMeasured) MEASURE_NS else MEASURE_NS / 2)) { // the first sooner
                val made = windowMade / (sampleRate * elapsed / 1e9) / tempo
                madeRatio = if (madeMeasured) madeRatio + (made - madeRatio) * 0.15 else made
                madeRatio = madeRatio.coerceIn(0.8, 1.5)
                madeMeasured = true
                windowStart = now
                windowMade = 0
            }
        }
        val error = ((queued - targetFrames).toDouble() / targetFrames).coerceIn(-1.0, 1.0)
        val ratio = (madeRatio * (1.0 + 0.04 * error)).coerceIn(0.75, 1.6)
        FrameStats.tempo(ratio)
        return ratio
    }

    /** The speaker ran dry: allow [RAISE_MS] more slack, at most once per [RAISE_COOLDOWN_NS] (one stall, one step). */
    private fun raiseTarget() {
        val now = System.nanoTime()
        if (targetFrames >= maxTargetFrames || now - lastRaiseNanos < RAISE_COOLDOWN_NS) return
        lastRaiseNanos = now
        targetFrames = minOf(maxTargetFrames, targetFrames + sampleRate * RAISE_MS / 1000)
    }

    /**
     * No stall for [LOWER_AFTER_NS]: give back [RAISE_MS] of the slack a stall added, so one slow moment doesn't leave
     * the sound behind the picture for the rest of the session.
     */
    private fun lowerTarget() {
        if (targetFrames <= baseTargetFrames) return
        val now = System.nanoTime()
        if (now - lastRaiseNanos < LOWER_AFTER_NS) return
        lastRaiseNanos = now
        targetFrames = maxOf(baseTargetFrames, targetFrames - sampleRate * RAISE_MS / 1000)
    }

    /** Below the target: produce a touch more; above it: a touch less. Proportional, capped at [MAX_DRIFT]. */
    private fun steer() {
        val error = ((targetFrames - queued()).toDouble() / targetFrames).coerceIn(-1.0, 1.0)
        // Quantised so a steady buffer doesn't set the rate every frame.
        val adjust = Math.round(error * MAX_DRIFT * STEPS) / STEPS.toDouble()
        setRate(sampleRate * (1.0 + adjust))
    }

    private companion object {
        const val MIN_RATE = 32000
        const val MAX_RATE = 48000
        const val FALLBACK_RATE = 48000
        const val TARGET_MS = 50
        const val DS_TARGET_MS = 60
        const val MAX_DRIFT = 0.005
        const val STEPS = 10_000
        const val RAISE_MS = 10
        const val RAISE_COOLDOWN_NS = 2_000_000_000L
        const val LOWER_AFTER_NS = 10_000_000_000L
        const val MEASURE_NS = 2_000_000_000L
    }
}
