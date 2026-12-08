package com.khumam.gbaduo.ds

import android.content.Context
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.player.PixelMenuDialog

/**
 * The DS core's picture setting: the 3D resolution, the DS's own 256x192 with the software renderer or the OpenGL ES
 * renderer at up to 8x. Each choice sets one or more of the core's options (see ds_core.cpp). Kept for every game,
 * and changeable in game from the quick menu: it takes effect on the next frame.
 */
object DsSettings {

    /** One choice of a [Setting]: what the player reads, and the core options it sets. */
    class Choice(val id: String, val label: String, val options: Map<String, String>)

    class Setting(val id: String, val title: String, val help: String, val choices: List<Choice>, val lighter: String, val better: String) {
        val default: Choice get() = choices.first()
    }

    val RESOLUTION = Setting("resolution", "3D resolution",
        "Draws 3D with OpenGL at a multiple of the DS's 256x192, for a sharp picture on a big screen. 2D (menus, " +
            "sprites) stays the DS's own. 4x and up need a fast tablet; 5x matches a 1280x960 screen.",
        listOf(
            Choice("native", "1x (DS's own, software)", mapOf("renderer" to "software", "scale" to "1")),
            Choice("gl1", "1x (OpenGL)", mapOf("renderer" to "opengl", "scale" to "1")),
            Choice("gl2", "2x (512x384)", mapOf("renderer" to "opengl", "scale" to "2")),
            Choice("gl3", "3x (768x576)", mapOf("renderer" to "opengl", "scale" to "3")),
            Choice("gl4", "4x (1024x768)", mapOf("renderer" to "opengl", "scale" to "4")),
            Choice("gl5", "5x (1280x960)", mapOf("renderer" to "opengl", "scale" to "5")),
            Choice("gl6", "6x (1536x1152)", mapOf("renderer" to "opengl", "scale" to "6")),
            Choice("gl8", "8x (2048x1536)", mapOf("renderer" to "opengl", "scale" to "8")),
        ), lighter = "native", better = "gl5")

    /**
     * What every DS game runs with: the JIT, the software renderer's 3D on a second core, the DS's own sound. Like
     * WaterMelonDS, the only choice is the 3D resolution; the rest were options that only ever cost speed.
     */
    private val FIXED = mapOf("jit" to "on", "threaded" to "on", "better_polygons" to "off", "interpolation" to "off")

    /** In the order Settings and the quick menu list them. */
    val ALL = listOf(RESOLUTION)

    private fun prefs(context: Context) = context.getSharedPreferences("ds_performance", Context.MODE_PRIVATE)

    fun current(context: Context, setting: Setting): Choice {
        val id = prefs(context).getString(setting.id, null)
        return setting.choices.firstOrNull { it.id == id } ?: setting.default
    }

    fun set(context: Context, setting: Setting, choice: Choice) {
        prefs(context).edit().putString(setting.id, choice.id).apply()
        apply(context)
    }

    /** Every setting to its [Setting.lighter] or [Setting.better] choice. */
    fun preset(context: Context, lighter: Boolean) {
        val editor = prefs(context).edit()
        for (setting in ALL) editor.putString(setting.id, if (lighter) setting.lighter else setting.better)
        editor.apply()
        apply(context)
    }

    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
        apply(context)
    }

    /**
     * Hands every setting to the core: before a game starts, and whenever one changes. Only while the DS core is the
     * one loaded: another console's core has no such options (and Settings must not load a core of its own).
     */
    fun apply(context: Context) {
        if (com.khumam.gbaduo.emu.NativeLibs.loaded != com.khumam.gbaduo.emu.Console.NDS) return
        FIXED.forEach { (key, value) -> NativeCore.setOption(key, value) }
        for (setting in ALL) current(context, setting).options.forEach { (key, value) -> NativeCore.setOption(key, value) }
    }

    fun summary(context: Context): String = "3D resolution: ${current(context, RESOLUTION).label}"

    /**
     * The settings as a menu: each row shows its choice; picking one lists its choices. [onClosed] runs when
     * the player leaves the menu (Back on the list).
     */
    fun showMenu(context: Context, onClosed: () -> Unit = {}) {
        val rows = ArrayList<Pair<String, () -> Unit>>()
        for (setting in ALL) rows += "${setting.title}: ${current(context, setting).label}" to { showSetting(context, setting, onClosed) }
        rows += "Done" to onClosed
        PixelMenuDialog(context, "DS picture", rows).apply { setOnCancelListener { onClosed() } }.show()
    }

    private fun showSetting(context: Context, setting: Setting, onClosed: () -> Unit) {
        val now = current(context, setting)
        val rows = setting.choices.map { choice ->
            (if (choice == now) "▶ ${choice.label}" else choice.label) to { set(context, setting, choice); showMenu(context, onClosed) }
        }
        PixelMenuDialog(context, setting.title, rows, focusIndex = setting.choices.indexOf(now).coerceAtLeast(0))
            .apply { setOnCancelListener { showMenu(context, onClosed) } }
            .show()
    }
}
