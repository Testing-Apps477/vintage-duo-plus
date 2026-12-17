package com.khumam.gbaduo

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * When the app closed by itself last time (a crash, in Kotlin or in a core), the next start shows what went wrong,
 * so it can be screenshotted or copied and sent: Android keeps why the app last ended, and for a crash in native
 * code its tombstone (where in which library it happened).
 */
object CrashReport {
    private const val PREFS = "crash_report"
    private const val SEEN = "seen"
    private const val FILE = "last_crash.txt"

    /** Keeps the stack of a Kotlin crash (Android gives none for those). */
    fun install(context: Context) {
        val file = File(context.filesDir, FILE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { file.writeText("Thread ${thread.name}\n${Log.getStackTraceString(error)}") }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Shows the last crash, once, if there is one not shown yet. */
    fun showIfAny(activity: Activity) {
        Thread {
            val text = runCatching { lastCrash(activity) }.getOrNull() ?: return@Thread
            activity.runOnUiThread { if (!activity.isFinishing && !activity.isDestroyed) show(activity, text) }
        }.start()
    }

    private fun lastCrash(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seen = prefs.getLong(SEEN, 0L)
        val am = context.getSystemService(ActivityManager::class.java) ?: return null
        val exit = am.getHistoricalProcessExitReasons(null, 0, 10).firstOrNull {
            it.reason == ApplicationExitInfo.REASON_CRASH || it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE
        } ?: return null
        if (exit.timestamp <= seen) return null
        prefs.edit().putLong(SEEN, exit.timestamp).apply()
        if (seen == 0L && System.currentTimeMillis() - exit.timestamp > 60 * 60 * 1000L) return null // from before this

        val out = StringBuilder()
        out.append("When: ").append(DateFormat.getDateTimeInstance().format(Date(exit.timestamp))).append('\n')
        out.append("App version: ").append(BuildConfig.VERSION_NAME).append('\n')
        out.append(if (exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) "Native crash" else "Crash")
        exit.description?.let { out.append(": ").append(it) }
        out.append('\n')
        if (exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
            val bytes = runCatching { exit.traceInputStream?.use { it.readBytes() } }.getOrNull()
            if (bytes != null) out.append('\n').append(tombstoneLines(bytes))
        } else {
            val file = File(context.filesDir, FILE)
            if (file.isFile && file.lastModified() >= exit.timestamp - 10_000L) out.append('\n').append(file.readText().take(4000))
        }
        return out.toString()
    }

    /**
     * The readable parts of a tombstone (a protobuf): the signal, the abort message, and each stack frame's library
     * and function, in order. Memory dumps and build ids are left out.
     */
    private fun tombstoneLines(bytes: ByteArray): String {
        val lines = ArrayList<String>()
        val run = StringBuilder()
        fun flush() {
            val s = run.toString()
            run.setLength(0)
            if (s.length < 4 || lines.size >= 60) return
            if (s.length >= 16 && s.all { it.isDigit() || it in 'a'..'f' }) return // a build id
            val useful = s.contains(".so") || s.contains("SIG") || s.contains("abort", ignoreCase = true) ||
                s.contains("(") || s.contains("::") || s.startsWith("_Z") || s.contains("fault", ignoreCase = true) ||
                s.contains(".apk") || s.contains("Cause", ignoreCase = true)
            if (useful && (lines.isEmpty() || lines.last() != s)) lines.add(s)
        }
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 0x20..0x7E) run.append(c.toChar()) else flush()
        }
        flush()
        return lines.joinToString("\n").ifEmpty { "(no details)" }
    }

    private fun show(activity: Activity, text: String) {
        val view = TextView(activity).apply {
            this.text = text
            setTextIsSelectable(true)
            textSize = 11f
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        AlertDialog.Builder(activity)
            .setTitle("The app closed last time")
            .setView(ScrollView(activity).apply { addView(view) })
            .setPositiveButton("Copy") { _, _ ->
                activity.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Crash report", text))
                Toast.makeText(activity, "Copied", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }
}
