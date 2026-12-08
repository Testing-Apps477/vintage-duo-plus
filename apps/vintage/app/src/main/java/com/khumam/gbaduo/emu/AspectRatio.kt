package com.khumam.gbaduo.emu

import android.content.Context

/**
 * The shape of the game picture (Settings > Aspect ratio). [ratio] is width / height; null means
 * "the game's own" for [ORIGINAL]: a SNES or NES game's 4:3 TV picture ([Console.displayAspect]), as RetroArch shows
 * it, or a handheld game's own pixel grid; the screen's own for [STRETCH], which fills it edge to edge.
 * [SQUARE_PIXELS] is the SNES and NES 256x224 grid with square pixels (the same as Original for the
 * other consoles: see [forConsole]).
 */
enum class AspectRatio(val id: String, val displayName: String, val ratio: Float?) {
    ORIGINAL("original", "Original", null),
    SQUARE_PIXELS("8_7", "Square pixels (SNES/NES 8:7)", 8f / 7f),
    FOUR_THREE("4_3", "4:3", 4f / 3f),
    SIXTEEN_NINE("16_9", "16:9", 16f / 9f),
    STRETCH("stretch", "Stretch to screen", null),
    ;

    companion object {
        fun byId(id: String?): AspectRatio = entries.firstOrNull { it.id == id } ?: ORIGINAL

        /** [chosen] as [console] can show it: Square pixels is a SNES/NES shape, Original for the rest. */
        fun forConsole(chosen: AspectRatio, console: Console): AspectRatio =
            if (chosen == SQUARE_PIXELS && console != Console.SNES && console != Console.NES) ORIGINAL else chosen
    }
}

/** The aspect ratio every game uses, on whichever screen it runs. Original until the player chooses another. */
object AspectSettings {
    private const val PREFS = "aspect"
    private const val KEY_DEFAULT = "default"

    fun default(context: Context): AspectRatio =
        AspectRatio.byId(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_DEFAULT, null))

    fun setDefault(context: Context, aspect: AspectRatio) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_DEFAULT, aspect.id).apply()
    }
}
