package com.khumam.gbaduo.n64

import android.content.Context
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.player.PixelMenuDialog

/**
 * The N64 core's picture and performance settings (Mupen64Plus-Next with GLideN64), in the same shape as
 * PsxSettings: short lists of choices, each setting one or more core options. Kept for every game and changeable
 * in game from the quick menu; the resolution applies when the game starts again.
 */
object N64Settings {

    class Choice(val id: String, val label: String, val options: Map<String, String>)

    class Setting(val id: String, val title: String, val help: String, val choices: List<Choice>, val lighter: String, val better: String) {
        val default: Choice get() = choices.first()
    }

    private const val P = "mupen64plus-"

    val RENDERER = Setting("renderer", "Renderer",
        "ParaLLEl-RDP (on Vulkan, as Gopher64) draws as the N64 did, fast on a modern GPU. GLideN64 can load " +
            "texture packs. Applies when the game starts again.",
        listOf(
            Choice("parallel", "ParaLLEl-RDP (as Gopher64)", mapOf(P + "rdp-plugin" to "parallel", P + "rsp-plugin" to "parallel")),
            Choice("gliden64", "GLideN64 (texture packs)", mapOf(P + "rdp-plugin" to "gliden64", P + "rsp-plugin" to "hle")),
        ), lighter = "parallel", better = "parallel")

    val UPSCALE = Setting("upscale", "Upscaling (ParaLLEl-RDP)",
        "How many times the N64's own resolution ParaLLEl-RDP draws at. Higher is sharper and needs more GPU. " +
            "Applies when the game starts again.",
        listOf(
            Choice("2x", "2x", mapOf(P + "parallel-rdp-upscaling" to "2x")),
            Choice("1x", "1x (N64's own)", mapOf(P + "parallel-rdp-upscaling" to "1x")),
            Choice("4x", "4x", mapOf(P + "parallel-rdp-upscaling" to "4x")),
        ), lighter = "1x", better = "4x")

    val RESOLUTION = Setting("resolution", "Resolution (GLideN64)",
        "How sharp the 3D is drawn. Higher needs a faster tablet. Applies when the game starts again.",
        listOf(
            Choice("640", "640x480 (2x)", mapOf(P + "43screensize" to "640x480")),
            Choice("320", "320x240 (N64's own)", mapOf(P + "43screensize" to "320x240")),
            Choice("960", "960x720 (3x)", mapOf(P + "43screensize" to "960x720")),
            Choice("1280", "1280x960 (4x)", mapOf(P + "43screensize" to "1280x960")),
            Choice("1920", "1920x1440 (6x)", mapOf(P + "43screensize" to "1920x1440")),
        ), lighter = "320", better = "960")

    val FILTERING = Setting("filtering", "Texture filtering",
        "Standard is smoother; 3-point is the N64's own way, slightly blockier.",
        listOf(
            Choice("standard", "Standard", mapOf(P + "BilinearMode" to "standard")),
            Choice("3point", "3-point (as on the N64)", mapOf(P + "BilinearMode" to "3point")),
        ), lighter = "standard", better = "3point")

    val AA = Setting("aa", "Anti-aliasing (FXAA)",
        "Smooths jagged edges a little, and softens textures a little.",
        listOf(
            Choice("off", "Off", mapOf(P + "FXAA" to "0")),
            Choice("on", "On", mapOf(P + "FXAA" to "1")),
        ), lighter = "off", better = "on")

    val FRAMEBUFFER = Setting("framebuffer", "Frame buffer effects",
        "Needed for some effects (Ocarina of Time's pause screen, Majora's Mask's blur). Off can be faster.",
        listOf(
            Choice("on", "On", mapOf(P + "EnableFBEmulation" to "True")),
            Choice("off", "Off (faster, may break effects)", mapOf(P + "EnableFBEmulation" to "False")),
        ), lighter = "on", better = "on")

    val STICK = Setting("stick", "Stick sensitivity",
        "How far the stick has to go for full speed. Higher reaches it sooner.",
        listOf(
            Choice("100", "Normal", mapOf(P + "astick-sensitivity" to "100")),
            Choice("110", "Higher", mapOf(P + "astick-sensitivity" to "110")),
            Choice("120", "Highest", mapOf(P + "astick-sensitivity" to "120")),
            Choice("90", "Lower", mapOf(P + "astick-sensitivity" to "90")),
        ), lighter = "100", better = "100")

    val PAK = Setting("pak", "Controller Pak",
        "What is plugged into the controller: a memory card for games that save to it, or a Rumble Pak.",
        listOf(
            Choice("memory", "Memory card", mapOf(P + "pak1" to "memory")),
            Choice("rumble", "Rumble Pak", mapOf(P + "pak1" to "rumble")),
            Choice("none", "Nothing", mapOf(P + "pak1" to "none")),
        ), lighter = "memory", better = "memory")

    val TEXTURES = Setting("textures", "Texture packs",
        "Loads a game's custom texture pack (added under N64 texture packs). Applies when the game starts again.",
        listOf(
            Choice("on", "On", mapOf(P + "txHiresEnable" to "True", P + "txHiresFullAlphaChannel" to "True",
                P + "EnableEnhancedHighResStorage" to "True")),
            Choice("off", "Off", mapOf(P + "txHiresEnable" to "False")),
        ), lighter = "on", better = "on")

    /** In the order Settings and the quick menu list them. */
    val ALL = listOf(RENDERER, UPSCALE, RESOLUTION, FILTERING, AA, FRAMEBUFFER, TEXTURES, STICK, PAK)

    private fun prefs(context: Context) = context.getSharedPreferences("n64_performance", Context.MODE_PRIVATE)

    fun current(context: Context, setting: Setting): Choice {
        val id = prefs(context).getString(setting.id, null)
        return setting.choices.firstOrNull { it.id == id } ?: setting.default
    }

    fun set(context: Context, setting: Setting, choice: Choice) {
        prefs(context).edit().putString(setting.id, choice.id).apply()
        apply(context)
    }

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

    /** Hands every setting to the core: before a game starts, and whenever one changes. */
    fun apply(context: Context) {
        if (com.khumam.gbaduo.emu.NativeLibs.loaded != com.khumam.gbaduo.emu.Console.N64) return
        for (setting in ALL) current(context, setting).options.forEach { (key, value) -> NativeCore.setOption(key, value) }
        if (safeStart) SAFE.forEach { (key, value) -> NativeCore.setOption(key, value) }
    }

    /**
     * The settings an N64 game starts with after the last start closed the app: the long-tried GLideN64 at 2x, no
     * texture pack. Only for that start; the chosen settings stay as they are.
     */
    private val SAFE = mapOf(P + "rdp-plugin" to "gliden64", P + "rsp-plugin" to "hle",
        P + "43screensize" to "640x480", P + "txHiresEnable" to "False")

    /** True while this game was started with [SAFE] settings. */
    var safeStart = false
        private set

    private fun guard(context: Context) = context.getSharedPreferences("n64_start", Context.MODE_PRIVATE)

    /**
     * Called as an N64 game starts. Returns true (and starts it with safe settings) when the last start never got
     * going: the app closed before [started]. Written at once, as the start may take the app down.
     */
    fun beginStart(context: Context): Boolean {
        val prefs = guard(context)
        safeStart = prefs.getBoolean("starting", false)
        prefs.edit().putBoolean("starting", !safeStart).commit()
        return safeStart
    }

    /** The game has been running a while, or was closed normally: the next start uses the chosen settings. */
    fun started(context: Context) {
        guard(context).edit().putBoolean("starting", false).apply()
    }

    fun summary(context: Context): String =
        if (current(context, RENDERER).id == "parallel") "ParaLLEl-RDP · ${current(context, UPSCALE).label}"
        else "${current(context, RESOLUTION).label} · ${current(context, FILTERING).label.lowercase()} filtering"

    fun showMenu(context: Context, onClosed: () -> Unit = {}) {
        val rows = ArrayList<Pair<String, () -> Unit>>()
        for (setting in ALL) rows += "${setting.title}: ${current(context, setting).label}" to { showSetting(context, setting, onClosed) }
        rows += "Add or remove texture packs" to {
            com.khumam.gbaduo.settings.N64TexturesActivity.open(context, N64Textures.lastGame(context))
            onClosed()
        }
        rows += "Lighter on the tablet (all)" to { preset(context, lighter = true); showMenu(context, onClosed) }
        rows += "Sharpest picture (all)" to { preset(context, lighter = false); showMenu(context, onClosed) }
        rows += "Back to defaults" to { reset(context); showMenu(context, onClosed) }
        rows += "Done" to onClosed
        PixelMenuDialog(context, "N64 picture and performance", rows).apply { setOnCancelListener { onClosed() } }.show()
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
