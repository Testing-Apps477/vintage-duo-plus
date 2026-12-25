package com.khumam.gbaduo.player

import android.content.Context
import java.util.Locale

/**
 * How fast every game runs all the time, in percent of the console's own speed (100 to 200). Apart from fast-forward,
 * which is held or toggled and multiplies this. Chosen in Settings or the quick menu, and kept for every game.
 */
object GameSpeed {
    private const val PREFS = "player"
    private const val KEY = "game_speed"
    const val NORMAL = 100

    val SPEEDS = (NORMAL..200 step 10).toList()

    fun get(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, NORMAL).takeIf { it in SPEEDS } ?: NORMAL

    fun set(context: Context, percent: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, percent).apply()
    }

    /** "1x (normal)", "1.1x" ... "2x". */
    fun label(percent: Int): String = when {
        percent == NORMAL -> "1x (normal)"
        percent % 100 == 0 -> "${percent / 100}x"
        else -> String.format(Locale.US, "%.1fx", percent / 100.0)
    }
}
