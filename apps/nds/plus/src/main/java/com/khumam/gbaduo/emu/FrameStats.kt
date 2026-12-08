package com.khumam.gbaduo.emu

/**
 * Where a frame's time goes, for the performance overlay (FPS + CPU): the emulated DS's own time (melonDS running one
 * frame) and the whole frame's work on the emu thread (the DS, sound, screens and companion), averaged over the last
 * second, and how many frames went over the time they had. Written on the emu thread, read on the main thread.
 */
object FrameStats {
    @Volatile private var coreSum = 0L
    @Volatile private var coreCount = 0
    @Volatile private var workSum = 0L
    @Volatile private var workCount = 0
    @Volatile private var late = 0

    fun core(nanos: Long) {
        coreSum += nanos
        coreCount++
    }

    fun work(nanos: Long, budgetNanos: Long) {
        workSum += nanos
        workCount++
        if (nanos > budgetNanos) late++
    }

    /** "DS 4.1 ms  frame 6.0 ms  late 0" since the last call, then starts over; null before any frame. */
    fun line(): String? {
        val cc = coreCount
        val wc = workCount
        if (cc == 0 || wc == 0) return null
        val text = "DS %.1f ms  frame %.1f ms  late %d".format(coreSum / cc / 1e6, workSum / wc / 1e6, late)
        coreSum = 0; coreCount = 0; workSum = 0; workCount = 0; late = 0
        return text
    }
}
