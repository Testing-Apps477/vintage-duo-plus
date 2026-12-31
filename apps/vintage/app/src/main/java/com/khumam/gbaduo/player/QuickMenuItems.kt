package com.khumam.gbaduo.player

import android.content.Context
import com.khumam.gbaduo.emu.Console

/**
 * What the quick menu shows: every optional row can be hidden in Settings > Quick menu, for each console on its own
 * (Resume and Quit always show). SharedPreferences `quick_menu`, a set of the hidden rows' ids per console.
 */
enum class QuickMenuItem(
    val id: String,
    val label: String,
    /** The consoles that have the row; null for all of them. */
    private val consoles: Set<Console>? = null,
    /** False for the rows only the Windows version's menu has (it lists its own, see QuickMenuRows.kt there). */
    private val phone: Boolean = true,
) {
    COMPANION("companion", "Companion screen"),
    SAVE_STATE("save", "Save state"),
    LOAD_STATE("load", "Load state"),
    UNDO_SAVE("undo_save", "Undo save state"),
    UNDO_LOAD("undo_load", "Undo load state"),
    TRANSFER("transfer", "Transfer saves"),
    GAME_SPEED("game_speed", "Game speed"),
    FF_SPEED("ff_speed", "Fast-forward speed"),
    CHEATS("cheats", "Cheats"),
    SWAP_DISC("disc", "Swap disc", setOf(Console.PSX)),
    PERFORMANCE("performance", "Picture and performance", setOf(Console.NDS, Console.PSX, Console.N64, Console.PSP)),
    SMOOTHING("smoothing", "Frame smoothing"),
    SIXTY_FPS("sixty_fps", "60 fps", setOf(Console.N64)),
    SHADER("shader", "Shader"),
    TILT("tilt", "Tilt-shift"),
    SCALING("scaling", "Integer scaling"),
    SCREEN_LAYOUT("screens", "Screen layout"),
    ACHIEVEMENTS("achievements", "RetroAchievements"),
    RESTART("restart", "Restart game"),
    CUSTOMIZE("customize", "Choose what this menu shows"),
    SECOND_DISPLAY("second_display", "Second display", phone = false),
    POINT("point", "Point with the controller", phone = false),
    REWIND("rewind", "Rewind", phone = false),
    PICTURE("picture", "Picture and shader", phone = false),
    WIDESCREEN("widescreen", "Widescreen", setOf(Console.N64, Console.PSX), phone = false),
    WIDE_VIEW("wide_view", "Wide view", setOf(Console.GBA, Console.SNES, Console.NES), phone = false),
    CONTROLS("controls", "Controller and hotkeys", phone = false),
    ACHIEVEMENT_RULES("achievement_rules", "Export achievement rules", phone = false),
    WINDOW("window", "Window and full screen", phone = false),
    ;

    fun isOn(console: Console): Boolean = consoles == null || console in consoles

    companion object {
        /** The rows the phone app's menu can have in [console]'s games. */
        fun of(console: Console): List<QuickMenuItem> = entries.filter { it.phone && it.isOn(console) }
    }
}

object QuickMenuItems {
    private const val PREFS = "quick_menu"
    /** One choice for every console, from before each had its own: what a console starts with. */
    private const val KEY_HIDDEN = "hidden"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(console: Console) = "${KEY_HIDDEN}_${console.id}"

    fun hidden(context: Context, console: Console): Set<String> = prefs(context).getStringSet(key(console), null) ?: before(context)

    private fun before(context: Context): Set<String> {
        val ids = prefs(context).getStringSet(KEY_HIDDEN, null) ?: return emptySet()
        // It was part of the companion's row.
        return if (QuickMenuItem.COMPANION.id in ids) ids + QuickMenuItem.SECOND_DISPLAY.id else ids
    }

    fun shown(context: Context, console: Console, item: QuickMenuItem): Boolean = item.id !in hidden(context, console)

    fun setShown(context: Context, console: Console, items: List<QuickMenuItem>, shown: Boolean) {
        val ids = items.map { it.id }.toSet()
        val next = hidden(context, console).let { if (shown) it - ids else it + ids }
        prefs(context).edit().putStringSet(key(console), next).apply()
    }

    fun reset(context: Context, console: Console) {
        prefs(context).edit().putStringSet(key(console), emptySet()).apply()
    }

    /** The console as the settings name it: the GBA's games include the Game Boy's. */
    fun name(console: Console): String = if (console == Console.GBA) "GBA, GBC and GB" else console.label
}
