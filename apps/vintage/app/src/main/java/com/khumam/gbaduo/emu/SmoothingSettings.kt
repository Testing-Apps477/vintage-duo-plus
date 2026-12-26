package com.khumam.gbaduo.emu

import android.content.Context

/**
 * Frame smoothing (see [FrameSmoother]): on or off for each console, and how it runs. On by default for the N64 and
 * the PS1, whose games often draw at 20 or 30 fps; off for the rest, whose games mostly run at a full 60.
 */
object SmoothingSettings {
    private const val PREFS = "frame_smoothing"
    private const val KEY_RATE = "rate"
    private const val KEY_STRENGTH = "strength"
    private const val KEY_NOTICE = "notice"
    private const val KEY_LOOK = "look"
    private const val KEY_CAMERA = "camera"
    private const val KEY_AGGRESSIVE = "aggressive"

    /** How each game is smoothed: Auto (by console), 2D (sprites and tiles, see [SpriteSmoother]) or 3D ([FrameSmoother]). */
    val modes = listOf("Auto", "2D", "3D")

    /** The game being played (its CRC-32), for its own Auto / 2D / 3D choice. Set when a game starts. */
    @Volatile var game: Long = 0L

    /** Consoles whose games Auto treats as 3D; the rest are smoothed as 2D. */
    private val auto3d = setOf(Console.N64, Console.PSX, Console.NDS, Console.PSP)

    /** The consoles offered (in Settings' order) and their on/off default. */
    val consoles: List<Pair<Console, Boolean>> = listOf(
        Console.N64 to true, Console.PSX to true, Console.PSP to false, Console.NDS to false,
        Console.SNES to false, Console.NES to false, Console.GBA to false,
    )

    val strengths = listOf("Careful", "Normal", "Bold")
    val rates = listOf(120, 90, 60)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun default(console: Console): Boolean = consoles.firstOrNull { it.first == console }?.second ?: false

    private fun key(console: Console): String = console.id

    fun enabled(context: Context, console: Console): Boolean = prefs(context).getBoolean(key(console), default(console))

    fun setEnabled(context: Context, console: Console, on: Boolean) {
        prefs(context).edit().putBoolean(key(console), on).apply()
    }

    /** The screen refreshes a second to ask for while smoothing: 120, 90 or 60 (the picture is made at that rate). */
    fun rate(context: Context): Int = prefs(context).getInt(KEY_RATE, 120).takeIf { it in rates } ?: 120

    /** The next rate in [rates], for a row that steps through them. */
    fun nextRate(rate: Int): Int = rates[(rates.indexOf(rate) + 1).mod(rates.size)]

    fun setRate(context: Context, rate: Int) {
        prefs(context).edit().putInt(KEY_RATE, rate).apply()
    }

    /** 0 careful, 1 normal, 2 bold: how readily a found motion is trusted. */
    fun strength(context: Context): Int = prefs(context).getInt(KEY_STRENGTH, 1).coerceIn(0, 2)

    fun setStrength(context: Context, strength: Int) {
        prefs(context).edit().putInt(KEY_STRENGTH, strength.coerceIn(0, 2)).apply()
    }

    /** 3D smoothing's look: Smooth (every in-between picture guessed) or Crisp (the real frame wherever a guess is unsure). */
    val looks = listOf("Smooth", "Crisp")

    /** 0 Smooth, 1 Crisp. */
    fun look(context: Context): Int = prefs(context).getInt(KEY_LOOK, 0).coerceIn(0, 1)

    fun setLook(context: Context, look: Int) {
        prefs(context).edit().putInt(KEY_LOOK, look.coerceIn(0, 1)).apply()
    }

    /**
     * N64 on GLideN64, 3D smoothing: also follow the game's own camera (how each frame's camera turned), not only the
     * motion guessed from the pictures. Off by default.
     */
    fun camera(context: Context): Boolean = prefs(context).getBoolean(KEY_CAMERA, false)

    fun setCamera(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_CAMERA, on).apply()
    }

    /** 3D smoothing: the aggressive test look (see [FrameSmoother.aggressive]), apart from Smooth / Crisp. Off by default. */
    fun aggressive(context: Context): Boolean = prefs(context).getBoolean(KEY_AGGRESSIVE, false)

    fun setAggressive(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_AGGRESSIVE, on).apply()
    }

    /** Show a short note when the hotkey, button or menu turns it on or off. */
    fun notice(context: Context): Boolean = prefs(context).getBoolean(KEY_NOTICE, true)

    fun setNotice(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_NOTICE, on).apply()
    }

    private fun modeKey(game: Long) = "mode_%08x".format(game)

    /** This game's choice: 0 Auto, 1 2D, 2 3D. */
    fun mode(context: Context, game: Long = this.game): Int = prefs(context).getInt(modeKey(game), 0).coerceIn(0, 2)

    fun setMode(context: Context, mode: Int, game: Long = this.game) {
        prefs(context).edit().putInt(modeKey(game), mode.coerceIn(0, 2)).apply()
    }

    /** True when this game is smoothed the 2D way, by its own choice or by its console's. */
    fun sprites(context: Context, console: Console = Console.current): Boolean = when (mode(context)) {
        1 -> true
        2 -> false
        else -> console !in auto3d
    }

    /** Applies the current console's choice to [views] (the game's view, and the DS's other screens). */
    fun apply(context: Context, views: List<GameView>) {
        val on = enabled(context, Console.current)
        val rate = rate(context)
        val strength = strength(context)
        val sprites = sprites(context)
        val crisp = look(context) == 1
        val camera = Console.current == Console.N64 && camera(context)
        val aggressive = aggressive(context)
        views.forEach { it.setSmoothing(on, rate, strength, sprites, crisp, camera, aggressive) }
    }
}
