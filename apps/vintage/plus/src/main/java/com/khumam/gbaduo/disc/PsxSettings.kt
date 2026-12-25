package com.khumam.gbaduo.disc

import android.content.Context
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.player.PixelMenuDialog

/**
 * The PlayStation core's performance settings, both ways: lighter on the tablet when a game drops
 * frames (frame skipping, underclocking, lighter sound, hi-res downscaling) and heavier for a better
 * game (the 2x enhanced resolution, overclocking, Gaussian sound, 24-bit movies). Each is a short list
 * of choices; each choice sets one or more of PCSX ReARMed's own options. Kept for every game, and
 * changeable in game from the quick menu: most take effect on the next frame.
 */
object PsxSettings {

    /** One choice of a [Setting]: what the player reads, and the core options it sets. */
    class Choice(val id: String, val label: String, val options: Map<String, String>)

    class Setting(val id: String, val title: String, val help: String, val choices: List<Choice>, val lighter: String, val better: String) {
        val default: Choice get() = choices.first()
    }

    private const val P = "pcsx_rearmed_"

    val RESOLUTION = Setting("resolution", "Resolution",
        "Draws 3D at twice the PlayStation's resolution, for a sharper picture. Needs a faster tablet.",
        listOf(
            Choice("native", "Native (PlayStation's own)", mapOf(P + "neon_enhancement_enable" to "disabled", P + "neon_enhancement_no_main" to "disabled")),
            Choice("2x", "2x sharper", mapOf(P + "neon_enhancement_enable" to "enabled", P + "neon_enhancement_no_main" to "disabled")),
            Choice("2x_fast", "2x sharper, speed hack (may glitch)", mapOf(P + "neon_enhancement_enable" to "enabled", P + "neon_enhancement_no_main" to "enabled")),
        ), lighter = "native", better = "2x")

    val FRAMESKIP = Setting("frameskip", "Frame skipping",
        "Skips drawing some frames when the tablet can't keep up, so the game and its sound keep full speed.",
        listOf(
            Choice("off", "Off", mapOf(P + "frameskip_type" to "disabled")),
            Choice("auto", "Auto: only when falling behind", mapOf(P + "frameskip_type" to "auto")),
            Choice("auto_early", "Auto, earlier", mapOf(P + "frameskip_type" to "auto_threshold", P + "frameskip_threshold" to "33")),
            Choice("half", "Always: draw every other frame", mapOf(P + "frameskip_type" to "fixed_interval", P + "frameskip_interval" to "1")),
        ), lighter = "auto", better = "off")

    val CPU = Setting("cpu", "CPU speed",
        "Overclocking fixes slowdown some games had on the console (FF7's battles, Gran Turismo) but takes more of the tablet; underclocking takes less, and may slow games down.",
        listOf(
            Choice("auto", "Normal", mapOf(P + "psxclock" to "auto")),
            Choice("over", "Overclock a little", mapOf(P + "psxclock" to "75")),
            Choice("over_max", "Overclock", mapOf(P + "psxclock" to "100")),
            Choice("under", "Underclock (lighter)", mapOf(P + "psxclock" to "45")),
        ), lighter = "auto", better = "over")

    val THREADED = Setting("threaded", "Threaded rendering",
        "Draws on a second CPU core. Usually faster; turn off if a game flickers.",
        listOf(
            Choice("auto", "Auto", mapOf(P + "gpu_thread_rendering" to "auto")),
            Choice("on", "On", mapOf(P + "gpu_thread_rendering" to "enabled")),
            Choice("off", "Off", mapOf(P + "gpu_thread_rendering" to "disabled")),
        ), lighter = "on", better = "auto")

    val HIRES = Setting("hires", "High-resolution modes",
        "A few games switch to 640x480 for menus or movies; showing those at 320x240 is lighter.",
        listOf(
            Choice("full", "Full detail", mapOf(P + "scale_hires" to "disabled")),
            Choice("downscale", "Downscale (lighter)", mapOf(P + "scale_hires" to "enabled")),
        ), lighter = "downscale", better = "full")

    val SOUND = Setting("sound", "Sound",
        "How carefully the sound chip is emulated. Reverb is the echo many games use.",
        listOf(
            Choice("normal", "Normal", mapOf(P + "spu_interpolation" to "simple", P + "spu_reverb" to "enabled")),
            Choice("best", "Best (Gaussian, like the console)", mapOf(P + "spu_interpolation" to "gaussian", P + "spu_reverb" to "enabled")),
            Choice("light", "Lighter (no reverb)", mapOf(P + "spu_interpolation" to "simple", P + "spu_reverb" to "disabled")),
            Choice("lightest", "Lightest", mapOf(P + "spu_interpolation" to "off", P + "spu_reverb" to "disabled")),
        ), lighter = "light", better = "best")

    val DITHERING = Setting("dithering", "Dithering",
        "The PlayStation's pattern of dots that fakes extra colours. Off gives smoother, cleaner gradients.",
        listOf(
            Choice("on", "On (as on the console)", mapOf(P + "dithering" to "enabled")),
            Choice("off", "Off (smoother)", mapOf(P + "dithering" to "disabled")),
        ), lighter = "on", better = "on")

    val MOVIES = Setting("movies", "24-bit movie colours",
        "Shows full-colour movies without banding. Applies when the game restarts.",
        listOf(
            Choice("off", "Off", mapOf(P + "rgb32_output" to "disabled")),
            Choice("on", "On", mapOf(P + "rgb32_output" to "enabled")),
        ), lighter = "off", better = "on")

    val LOADING = Setting("loading", "Fast disc loading",
        "Makes the disc drive far faster than the console's. Shorter loads, but some games can crash.",
        listOf(
            Choice("off", "Off", mapOf(P + "cd_turbo" to "disabled")),
            Choice("on", "On (may crash some games)", mapOf(P + "cd_turbo" to "enabled")),
        ), lighter = "off", better = "off")

    /** In the order Settings and the quick menu list them. */
    val ALL = listOf(RESOLUTION, FRAMESKIP, CPU, THREADED, HIRES, SOUND, DITHERING, MOVIES, LOADING)

    private fun prefs(context: Context) = context.getSharedPreferences("psx_performance", Context.MODE_PRIVATE)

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

    /** Hands every setting, and the BIOS choice, to the core: before a game starts, and whenever one changes. */
    fun apply(context: Context) {
        // Only the PS1 library has these options; a game loaded later reads them then.
        if (com.khumam.gbaduo.emu.NativeLibs.loaded != com.khumam.gbaduo.emu.Console.PSX) return
        for (setting in ALL) current(context, setting).options.forEach { (key, value) -> NativeCore.setOption(key, value) }
        // The dump watches the game's drawing on the emulation thread, so nothing may be drawn on another.
        val dumping = PsxTextureDump.isOn(context)
        if (dumping) NativeCore.setOption(P + "gpu_thread_rendering", "disabled")
        NativeCore.setTextureDump(if (dumping) PsxTextureDump.folder(context).absolutePath else null)
        NativeCore.setOption(P + "bios", if (Bios.useHle(context)) "HLE" else "auto")
        NativeCore.setOption(P + "show_bios_bootlogo", if (Bios.showBootLogo(context)) "enabled_no_pcsx" else "disabled")
    }

    fun summary(context: Context): String =
        "${current(context, RESOLUTION).label} · frame skip ${current(context, FRAMESKIP).label.substringBefore(':').lowercase()} · CPU ${current(context, CPU).label.lowercase()}"

    /**
     * The settings as a menu: each row shows its choice; picking one lists its choices. [onClosed] runs when
     * the player leaves the menu (Back on the list).
     */
    fun showMenu(context: Context, onClosed: () -> Unit = {}) {
        val rows = ArrayList<Pair<String, () -> Unit>>()
        for (setting in ALL) rows += "${setting.title}: ${current(context, setting).label}" to { showSetting(context, setting, onClosed) }
        rows += PsxTextureDump.label(context) to {
            PsxTextureDump.set(context, !PsxTextureDump.isOn(context))
            showMenu(context, onClosed)
        }
        rows += "Lighter on the tablet (all)" to { preset(context, lighter = true); showMenu(context, onClosed) }
        rows += "Best picture and sound (all)" to { preset(context, lighter = false); showMenu(context, onClosed) }
        rows += "Back to defaults" to { reset(context); showMenu(context, onClosed) }
        rows += "Done" to onClosed
        PixelMenuDialog(context, "PS1 performance", rows).apply { setOnCancelListener { onClosed() } }.show()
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
