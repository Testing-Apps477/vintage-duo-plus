package com.khumam.gbaduo.disc

import android.content.Context
import android.widget.Toast
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.player.PixelMenuDialog
import com.khumam.gbaduo.storage.GameSettings
import java.io.File

/**
 * The PlayStation cores' settings, a list for each emulator (see [PsxEmulator]).
 *
 * PCSX ReARMed's are performance settings, both ways: lighter on the tablet when a game drops
 * frames (frame skipping, underclocking, lighter sound, hi-res downscaling) and heavier for a better
 * game (the 2x enhanced resolution, overclocking, Gaussian sound, 24-bit movies). Each is a short list
 * of choices; each choice sets one or more of the core's own options. SwanStation's are fewer: it's for a
 * better picture, and only the resolution makes it much lighter. Kept for every game, and
 * changeable in game from the quick menu: most take effect on the next frame.
 */
object PsxSettings {

    /** One choice of a [Setting]: what the player reads, and the core options it sets. */
    class Choice(val id: String, val label: String, val options: Map<String, String>)

    class Setting(val id: String, val title: String, val help: String, val choices: List<Choice>, val lighter: String, val better: String) {
        val default: Choice get() = choices.first()
    }

    private const val P = "pcsx_rearmed_"
    private const val S = "swanstation_"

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

    val SWAN_RESOLUTION = Setting("swan_resolution", "Resolution",
        "How sharp SwanStation draws, next to the PlayStation. HD textures need 2x or more to show, and look best at 4x. Lower it if a game drops frames.",
        listOf("4", "3", "2", "1").map {
            Choice(it, if (it == "1") "Native (PlayStation's own)" else "${it}x sharper", mapOf(S + "GPU_ResolutionScale" to it))
        }, lighter = "2", better = "4")

    val SWAN_TEXTURES = Setting("swan_textures", "HD texture pack",
        "Loads the game's texture pack, if it has one. Applies the next time the game is opened.",
        listOf(Choice("on", "On", emptyMap()), Choice("off", "Off (the game's own textures)", emptyMap())), lighter = "on", better = "on")

    val SWAN_FILTER = Setting("swan_filter", "Texture smoothing",
        "Smooths the game's own textures. Off keeps their pixels crisp. HD textures don't need it.",
        listOf(
            Choice("off", "Off", mapOf(S + "GPU_TextureFilter" to "Nearest")),
            Choice("bilinear", "Smooth", mapOf(S + "GPU_TextureFilter" to "BilinearBinAlpha")),
            Choice("xbr", "Redraw edges (xBR, heavy)", mapOf(S + "GPU_TextureFilter" to "xBRBinAlpha")),
        ), lighter = "off", better = "off")

    val SWAN_PGXP = Setting("swan_pgxp", "Steady 3D (PGXP)",
        "Stops the wobble of PlayStation 3D: models and floors keep their shape. Takes more of the tablet, and a few games glitch.",
        listOf(
            Choice("off", "Off (as on the console)", mapOf(S + "GPU_PGXPEnable" to "false")),
            Choice("on", "On", mapOf(S + "GPU_PGXPEnable" to "true")),
        ), lighter = "off", better = "on")

    val SWAN_CPU = Setting("swan_cpu", "CPU speed",
        "Overclocking fixes slowdown some games had on the console but takes more of the tablet.",
        listOf(
            Choice("normal", "Normal", mapOf(S + "CPU_Overclock" to "100")),
            Choice("over", "Overclock a little (125%)", mapOf(S + "CPU_Overclock" to "125")),
            Choice("over_max", "Overclock (150%)", mapOf(S + "CPU_Overclock" to "150")),
        ), lighter = "normal", better = "normal")

    val SWAN_LOADING = Setting("swan_loading", "Fast disc loading",
        "Makes the disc drive faster than the console's. Shorter loads, but some games can break.",
        listOf(
            Choice("off", "Off", mapOf(S + "CDROM_ReadSpeedup" to "1")),
            Choice("on", "On, 4x (may break some games)", mapOf(S + "CDROM_ReadSpeedup" to "4")),
        ), lighter = "off", better = "off")

    /** SwanStation's, in the order Settings and the quick menu list them. */
    val SWANSTATION = listOf(SWAN_RESOLUTION, SWAN_TEXTURES, SWAN_FILTER, SWAN_PGXP, SWAN_CPU, SWAN_LOADING)

    /** PCSX ReARMed's, in the order Settings and the quick menu list them. */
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

    /** Every one of [settings] to its [Setting.lighter] or [Setting.better] choice. */
    fun preset(context: Context, lighter: Boolean, settings: List<Setting> = ALL) {
        val editor = prefs(context).edit()
        for (setting in settings) editor.putString(setting.id, if (lighter) setting.lighter else setting.better)
        editor.apply()
        apply(context)
    }

    fun reset(context: Context, settings: List<Setting> = ALL + SWANSTATION) {
        val editor = prefs(context).edit()
        for (setting in settings) editor.remove(setting.id)
        editor.apply()
        apply(context)
    }

    /** The PS1 game that runs, or starts: its own settings, and its disc's serial. */
    private class Game(val settings: GameSettings, val serial: String)
    private var game: Game? = null

    /**
     * Readies the core for a game that starts: the emulator its [settings] name, with its HD textures, and everything
     * [apply] sets.
     */
    fun start(context: Context, settings: GameSettings, serial: String) {
        game = Game(settings, serial)
        val swan = PsxEmulator.of(settings) == PsxEmulator.SWANSTATION
        val textures = if (swan && current(context, SWAN_TEXTURES).id == "on") PsxTextures.packFor(context, serial) else null
        NativeCore.setPsxEmulator(swan, textures?.absolutePath, File(context.filesDir, "psx-shaders").apply { mkdirs() }.absolutePath)
        // Only as a game starts: the core falls back to drawing on the CPU by itself when there's no Vulkan.
        NativeCore.setOption(S + "GPU_Renderer", "Vulkan")
        NativeCore.setOption(S + "TextureReplacements_EnableVRAMWriteReplacements", if (textures != null) "true" else "false")
        // HD textures have more colours than the console's 15 bits can show.
        NativeCore.setOption(S + "GPU_TrueColor", "true")
        NativeCore.setOption(S + "Display_ShowOSDMessages", "false")
        apply(context)
    }

    /** Hands every setting, and the BIOS choice, to the core: before a game starts, and whenever one changes. */
    fun apply(context: Context) {
        // Only the PS1 library has these options; a game loaded later reads them then.
        if (com.khumam.gbaduo.emu.NativeLibs.loaded != com.khumam.gbaduo.emu.Console.PSX) return
        for (setting in ALL + SWANSTATION) current(context, setting).options.forEach { (key, value) -> NativeCore.setOption(key, value) }
        // The dump watches the game's drawing on the emulation thread, so nothing may be drawn on another.
        val dumping = PsxTextureDump.isOn(context)
        if (dumping) NativeCore.setOption(P + "gpu_thread_rendering", "disabled")
        NativeCore.setTextureDump(if (dumping) PsxTextureDump.folder(context).absolutePath else null)
        NativeCore.setOption(P + "bios", if (Bios.useHle(context)) "HLE" else "auto")
        NativeCore.setOption(P + "show_bios_bootlogo", if (Bios.showBootLogo(context)) "enabled_no_pcsx" else "disabled")
        NativeCore.setOption(S + "BIOS_PatchFastBoot", if (Bios.showBootLogo(context)) "false" else "true")
    }

    fun summary(context: Context): String =
        "${current(context, RESOLUTION).label} · frame skip ${current(context, FRAMESKIP).label.substringBefore(':').lowercase()} · CPU ${current(context, CPU).label.lowercase()}"

    /**
     * The settings as a menu: each row shows its choice; picking one lists its choices. [onClosed] runs when
     * the player leaves the menu (Back on the list).
     */
    fun showMenu(context: Context, onClosed: () -> Unit = {}) {
        val swan = NativeCore.psxOnSwanStation()
        val settings = if (swan) SWANSTATION else ALL
        val rows = ArrayList<Pair<String, () -> Unit>>()
        game?.let { game ->
            val next = PsxEmulator.of(game.settings)
            val restart = if ((next == PsxEmulator.SWANSTATION) != swan) "  (when reopened)" else ""
            rows += "Emulator: ${next.label}$restart" to { showEmulators(context, game.settings, onClosed) }
            rows += "HD texture packs: add or remove" to {
                com.khumam.gbaduo.settings.PsxTexturesActivity.open(context, game.serial)
                onClosed()
            }
        }
        for (setting in settings) rows += "${setting.title}: ${current(context, setting).label}" to { showSetting(context, setting, onClosed) }
        // The dump is PCSX ReARMed's; its pictures make packs for SwanStation.
        if (!swan && PsxTextureDump.AVAILABLE) rows += PsxTextureDump.label(context) to {
            PsxTextureDump.set(context, !PsxTextureDump.isOn(context))
            showMenu(context, onClosed)
        }
        rows += "Lighter on the tablet (all)" to { preset(context, lighter = true, settings); showMenu(context, onClosed) }
        rows += "Best picture and sound (all)" to { preset(context, lighter = false, settings); showMenu(context, onClosed) }
        rows += "Back to defaults" to { reset(context, settings); showMenu(context, onClosed) }
        rows += "Done" to onClosed
        val title = if (swan && !NativeCore.psxOnGpu()) "SwanStation without Vulkan: no HD" else "PS1 performance"
        PixelMenuDialog(context, title, rows).apply { setOnCancelListener { onClosed() } }.show()
    }

    private fun showEmulators(context: Context, settings: GameSettings, onClosed: () -> Unit) {
        val now = PsxEmulator.of(settings)
        val about = mapOf(PsxEmulator.PCSX to "light, for most games", PsxEmulator.SWANSTATION to "HD textures and up to 4x, needs a fast tablet")
        val rows = PsxEmulator.entries.map { emulator ->
            "${if (emulator == now) "▶ " else ""}${emulator.label}: ${about[emulator]}" to {
                PsxEmulator.choose(settings, emulator)
                if (emulator != now) Toast.makeText(context, "Quit the game and open it again to play on ${emulator.label}. Save in the game first: " +
                    "the memory card carries over, save states don't.", Toast.LENGTH_LONG).show()
                showMenu(context, onClosed)
            }
        }
        PixelMenuDialog(context, "Emulator for this game", rows, focusIndex = now.ordinal)
            .apply { setOnCancelListener { showMenu(context, onClosed) } }
            .show()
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
