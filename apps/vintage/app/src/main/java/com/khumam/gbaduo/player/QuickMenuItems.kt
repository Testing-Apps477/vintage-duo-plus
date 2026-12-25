package com.khumam.gbaduo.player

import android.content.Context

/**
 * What the quick menu shows: every optional row can be hidden in Settings > Quick menu (Resume and Quit always
 * show). SharedPreferences `quick_menu`, a set of the hidden rows' ids.
 */
enum class QuickMenuItem(val id: String, val label: String) {
    COMPANION("companion", "Companion screen"),
    SAVE_STATE("save", "Save state"),
    LOAD_STATE("load", "Load state"),
    UNDO_SAVE("undo_save", "Undo save state"),
    UNDO_LOAD("undo_load", "Undo load state"),
    GAME_SPEED("game_speed", "Game speed"),
    FF_SPEED("ff_speed", "Fast-forward speed"),
    CHEATS("cheats", "Cheats"),
    SWAP_DISC("disc", "Swap disc (PS1)"),
    PERFORMANCE("performance", "DS / PS1 performance"),
    SMOOTHING("smoothing", "Frame smoothing"),
    SIXTY_FPS("sixty_fps", "60 fps (N64)"),
    SHADER("shader", "Shader"),
    TILT("tilt", "Tilt-shift"),
    SCALING("scaling", "Integer scaling"),
    SCREEN_LAYOUT("screens", "Screen layout"),
    ACHIEVEMENTS("achievements", "RetroAchievements"),
    RESTART("restart", "Restart game"),
}

object QuickMenuItems {
    private const val PREFS = "quick_menu"
    private const val KEY_HIDDEN = "hidden"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hidden(context: Context): Set<String> = prefs(context).getStringSet(KEY_HIDDEN, emptySet()) ?: emptySet()

    fun shown(context: Context, item: QuickMenuItem): Boolean = item.id !in hidden(context)

    fun setShown(context: Context, item: QuickMenuItem, shown: Boolean) {
        val next = hidden(context).toMutableSet().apply { if (shown) remove(item.id) else add(item.id) }
        prefs(context).edit().putStringSet(KEY_HIDDEN, next).apply()
    }

    fun reset(context: Context) {
        prefs(context).edit().remove(KEY_HIDDEN).apply()
    }
}
