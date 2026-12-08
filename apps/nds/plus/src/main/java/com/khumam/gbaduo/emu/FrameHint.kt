package com.khumam.gbaduo.emu

import android.content.Context
import android.os.Build
import android.os.PerformanceHintManager
import android.annotation.TargetApi

/**
 * Tells Android how long each frame's work took against the time a frame has (its performance hint API, Android 12
 * and up), for the emu thread and the core's helper threads together.
 *
 * Without it the CPU governor sees a thread that works a few milliseconds and then sleeps out the rest of the frame,
 * keeps the clocks low and lets the scheduler park the thread on a slow core: frames then run long now and then and
 * the game stutters, lighter settings included. With it the system raises the clocks (and picks the cores) so the work
 * fits the frame. WaterMelonDS (a melonDS fork that runs smoothly on the same phones) does the same.
 *
 * Emu thread only. Does nothing where the API or a session isn't available.
 */
class FrameHint(context: Context) {

    private val manager: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { context.getSystemService(PerformanceHintManager::class.java) }.getOrNull()
    } else {
        null
    }
    private var session: Any? = null
    private var threads = IntArray(0)
    private var target = 0L

    /** The threads in the session (the emu thread first) and the time one frame has; a new session when they change. */
    fun update(threadIds: IntArray, targetNanos: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager == null || targetNanos <= 0) return
        if (!threadIds.contentEquals(threads)) {
            close()
            threads = threadIds
            target = targetNanos
            session = Api31.create(manager, threadIds, targetNanos)
            return
        }
        if (targetNanos != target) {
            target = targetNanos
            session?.let { Api31.target(it, targetNanos) }
        }
    }

    /** How long this frame's work took (its sleep left out). */
    fun report(workNanos: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || workNanos <= 0) return
        session?.let { Api31.report(it, workNanos) }
    }

    fun close() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) session?.let { Api31.close(it) }
        session = null
        threads = IntArray(0)
    }

    @TargetApi(Build.VERSION_CODES.S)
    private object Api31 {
        // A thread that ended between listing and creating, or a refusal: no session, and play goes on as before.
        fun create(manager: Any, threadIds: IntArray, targetNanos: Long): Any? =
            runCatching { (manager as PerformanceHintManager).createHintSession(threadIds, targetNanos) }.getOrNull()

        fun target(session: Any, nanos: Long) {
            runCatching { (session as PerformanceHintManager.Session).updateTargetWorkDuration(nanos) }
        }

        fun report(session: Any, nanos: Long) {
            runCatching { (session as PerformanceHintManager.Session).reportActualWorkDuration(nanos) }
        }

        fun close(session: Any) {
            runCatching { (session as PerformanceHintManager.Session).close() }
        }
    }
}
