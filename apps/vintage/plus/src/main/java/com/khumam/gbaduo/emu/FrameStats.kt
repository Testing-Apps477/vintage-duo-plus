package com.khumam.gbaduo.emu

/**
 * Where a frame's time goes, for the performance overlay (FPS + CPU), averaged over the last second:
 * - the emulated console's own time (the core running one frame) and the whole frame's work on the emu thread, and how
 *   many frames went over the time they had;
 * - the sound: how much is queued for the speaker against what it aims for, how often it ran dry, how long writes
 *   waited on it, and how many frames gave no sound;
 * - the screen: pictures drawn a second, refreshes missed (a gap of over 1.5 refreshes), the longest gap;
 * - frame smoothing: new frames it got a second, and the GPU's time for finding the motion and for each picture.
 * Written on the emu and GL threads, read on the main thread; a second's numbers may be a frame off, which is fine here.
 */
object FrameStats {
    @Volatile var label = "Core"

    @Volatile private var coreSum = 0L
    @Volatile private var coreCount = 0
    @Volatile private var workSum = 0L
    @Volatile private var workCount = 0
    @Volatile private var late = 0
    @Volatile private var since = 0L
    @Volatile private var rewindSum = 0L
    @Volatile private var pictureOutSum = 0L

    @Volatile private var queuedSum = 0L
    @Volatile private var queuedCount = 0
    @Volatile private var queuedMin = Long.MAX_VALUE
    @Volatile private var targetFrames = 0
    @Volatile private var audioRate = 0
    @Volatile private var dry = 0
    @Volatile private var silent = 0
    @Volatile private var waitSum = 0L
    @Volatile private var waitMax = 0L
    @Volatile private var cuts = 0
    @Volatile private var madeFrames = 0L
    @Volatile private var madeCount = 0
    @Volatile private var catchUps = 0
    @Volatile private var tempoSum = 0.0
    @Volatile private var tempoCount = 0
    @Volatile private var cutFrames = 0L

    @Volatile private var draws = 0
    @Volatile private var missed = 0
    @Volatile private var gapMax = 0L
    @Volatile private var lastDraw = 0L
    @Volatile private var smoothing = false
    @Volatile private var pushes = 0
    @Volatile private var motionSum = 0L
    @Volatile private var motionCount = 0
    @Volatile private var motionMax = 0L
    @Volatile private var pictureSum = 0L
    @Volatile private var pictureCount = 0
    @Volatile private var pictureMax = 0L

    fun core(nanos: Long) {
        coreSum += nanos
        coreCount++
    }

    /** Time the rewind spent saving this frame's point. */
    fun rewind(nanos: Long) {
        rewindSum += nanos
    }

    /** Time handing this frame's picture to the screens. */
    fun pictureOut(nanos: Long) {
        pictureOutSum += nanos
    }

    /** The core made [frames] of sound for one game frame. */
    fun made(frames: Int) {
        madeFrames += frames
        madeCount++
    }

    /** A game frame's sound played a little faster to bring an overfull queue back down. */
    fun catchUp() {
        catchUps++
    }

    /** N64: the tempo a game frame's sound was played at (1.0: as the core made it). */
    fun tempo(ratio: Double) {
        tempoSum += ratio
        tempoCount++
    }

    /** A write to the speaker that didn't fit: [frames] of sound were left out (heard as a crackle). */
    fun cut(frames: Int) {
        cuts++
        cutFrames += frames
    }

    fun work(nanos: Long, budgetNanos: Long) {
        workSum += nanos
        workCount++
        if (nanos > budgetNanos) late++
    }

    /** One write to the speaker: [queued] frames were waiting before it, the aim is [target], [rate] frames a second. */
    fun audio(queued: Long, target: Int, rate: Int, ranDry: Boolean, waitNanos: Long) {
        queuedSum += queued
        queuedCount++
        if (queued < queuedMin) queuedMin = queued
        targetFrames = target
        audioRate = rate
        if (ranDry) dry++
        waitSum += waitNanos
        if (waitNanos > waitMax) waitMax = waitNanos
    }

    /** A frame that gave the speaker no sound. */
    fun noAudio() {
        silent++
    }

    /** A picture drawn at [now] (System.nanoTime); [refreshNanos]: the time one screen refresh should take. */
    fun draw(now: Long, refreshNanos: Long, smoothingOn: Boolean) {
        val gap = now - lastDraw
        if (lastDraw != 0L && gap < 1_000_000_000L) {
            draws++
            if (gap > refreshNanos * 3 / 2) missed++
            if (gap > gapMax) gapMax = gap
        }
        lastDraw = now
        smoothing = smoothingOn
    }

    fun smoothPush() {
        pushes++
    }

    fun motionGpu(nanos: Long) {
        motionSum += nanos
        motionCount++
        if (nanos > motionMax) motionMax = nanos
    }

    fun pictureGpu(nanos: Long) {
        pictureSum += nanos
        pictureCount++
        if (nanos > pictureMax) pictureMax = nanos
    }

    /** The lines since the last call, then starts over; null before any frame. */
    fun line(): String? {
        val cc = coreCount
        val wc = workCount
        if (cc == 0 || wc == 0) return null
        val ms = { nanos: Long -> nanos / 1e6 }
        // Game frames run per second of real time: the game's speed (60 for most games at full speed, more while
        // fast-forwarding).
        val now = System.nanoTime()
        val speed = if (since != 0L && now > since) cc * 1e9 / (now - since) else 0.0
        since = now
        val lines = mutableListOf(
            "%s %.1f ms  frame %.1f ms  late %d  (rewind %.1f  picture %.1f)  game %.1f/s".format(
                label, ms(coreSum / cc), ms(workSum / wc), late, ms(rewindSum / wc), ms(pictureOutSum / wc), speed,
            ),
        )
        val qc = queuedCount
        if (qc > 0 && audioRate > 0) {
            val toMs = { frames: Long -> frames * 1000.0 / audioRate }
            lines += "Sound %.0f ms (low %.0f, aim %.0f)  dry %d  silent %d  wait %.1f/%.1f ms  cut %d (%.0f ms)".format(
                toMs(queuedSum / qc), toMs(queuedMin), toMs(targetFrames.toLong()), dry, silent,
                ms(waitSum / qc), ms(waitMax), cuts, toMs(cutFrames),
            )
            if (madeCount > 0) lines[lines.size - 1] += "  made %.1f ms/frame  catch-up %d".format(
                toMs(madeFrames) / madeCount, catchUps,
            )
            if (tempoCount > 0) lines[lines.size - 1] += "  tempo %.3f".format(tempoSum / tempoCount)
        }
        if (draws > 0) {
            var screen = "Screen %d/s  missed %d  gap %.0f ms".format(draws, missed, ms(gapMax))
            if (smoothing) {
                screen += "  smooth %d new/s".format(pushes)
                if (motionCount > 0) screen += "  GPU motion %.1f/%.1f ms".format(ms(motionSum / motionCount), ms(motionMax))
                if (pictureCount > 0) screen += "  picture %.1f/%.1f ms".format(ms(pictureSum / pictureCount), ms(pictureMax))
            }
            lines += screen
        }
        coreSum = 0; coreCount = 0; workSum = 0; workCount = 0; late = 0; rewindSum = 0; pictureOutSum = 0; cuts = 0; cutFrames = 0; madeFrames = 0; madeCount = 0; catchUps = 0; tempoSum = 0.0; tempoCount = 0
        queuedSum = 0; queuedCount = 0; queuedMin = Long.MAX_VALUE; dry = 0; silent = 0; waitSum = 0; waitMax = 0
        draws = 0; missed = 0; gapMax = 0; pushes = 0
        motionSum = 0; motionCount = 0; motionMax = 0; pictureSum = 0; pictureCount = 0; pictureMax = 0
        return lines.joinToString("\n")
    }
}
