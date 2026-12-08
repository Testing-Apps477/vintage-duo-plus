package com.khumam.gbaduo.player

import android.content.Context

/**
 * How fast fast-forward runs: frames played for each one shown (2x to 10x). Chosen in Settings or the quick
 * menu, and kept for every game. A game that can't keep up runs as fast as the device manages.
 */
object FastForwardSpeed {
    private const val PREFS = "player"
    private const val KEY = "ff_speed"
    private const val DEFAULT = 2

    val SPEEDS = listOf(2, 3, 4, 5, 6, 8, 10)

    fun get(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, DEFAULT).takeIf { it in SPEEDS } ?: DEFAULT

    fun set(context: Context, speed: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, speed).apply()
    }
}
