package com.khumam.gbaduo.psp

import android.content.Context
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.emu.NativeLibs
import com.khumam.gbaduo.player.PixelMenuDialog

/**
 * The PSP core's picture and performance settings (PPSSPP), in the same shape as N64Settings: short lists of choices,
 * each setting one or more core options. Kept for every game and changeable in game from the quick menu.
 */
object PspSettings {

    class Choice(val id: String, val label: String, val options: Map<String, String>)

    /** [restart]: it only takes effect when the game starts again. */
    class Setting(val id: String, val title: String, val help: String, val choices: List<Choice>, val lighter: String, val better: String,
                  val restart: Boolean = false) {
        val default: Choice get() = choices.first()
    }

    private const val P = "ppsspp_"

    val RESOLUTION = Setting("resolution", "Resolution",
        "How sharp the 3D is drawn. Higher needs a faster device.",
        listOf(
            Choice("2x", "960x544 (2x)", mapOf(P + "internal_resolution" to "960x544")),
            Choice("1x", "480x272 (PSP's own)", mapOf(P + "internal_resolution" to "480x272")),
            Choice("3x", "1440x816 (3x)", mapOf(P + "internal_resolution" to "1440x816")),
            Choice("4x", "1920x1088 (4x)", mapOf(P + "internal_resolution" to "1920x1088")),
        ), lighter = "1x", better = "3x")

    val FRAMESKIP = Setting("frameskip", "Frameskip",
        "Draws fewer pictures so a heavy game keeps its speed. Auto skips one only when the game falls behind.",
        listOf(
            Choice("off", "Off", mapOf(P + "auto_frameskip" to "disabled", P + "frameskip" to "disabled")),
            Choice("auto", "Auto", mapOf(P + "auto_frameskip" to "enabled", P + "frameskip" to "1")),
            Choice("1", "Skip 1 of 2", mapOf(P + "auto_frameskip" to "disabled", P + "frameskip" to "1")),
            Choice("2", "Skip 2 of 3", mapOf(P + "auto_frameskip" to "disabled", P + "frameskip" to "2")),
        ), lighter = "auto", better = "off")

    val BUFFER = Setting("buffer", "Picture buffer",
        "Pictures prepared ahead. More is steadier in heavy games; fewer makes the buttons answer sooner.",
        listOf(
            Choice("1", "1 picture", mapOf(P + "inflight_frames" to "Up to 1")),
            Choice("0", "None (least delay)", mapOf(P + "inflight_frames" to "No buffer")),
            Choice("2", "2 pictures (steadiest)", mapOf(P + "inflight_frames" to "Up to 2")),
        ), lighter = "2", better = "1", restart = true)

    val EFFECTS = Setting("effects", "Buffer effects",
        "Needed for glow, blur and some menus. Off is faster, but some games show nothing.",
        listOf(
            Choice("on", "On", mapOf(P + "skip_buffer_effects" to "disabled")),
            Choice("off", "Off (faster, breaks some games)", mapOf(P + "skip_buffer_effects" to "enabled")),
        ), lighter = "on", better = "on")

    val EFFECTS_SIZE = Setting("effects_size", "Lower resolution for effects",
        "Draws glow and blur at a lower resolution: fixes doubled or blurry pictures above 1x in some games.",
        listOf(
            Choice("off", "Off", mapOf(P + "lower_resolution_for_effects" to "disabled")),
            Choice("safe", "Safe", mapOf(P + "lower_resolution_for_effects" to "Safe")),
            Choice("balanced", "Balanced", mapOf(P + "lower_resolution_for_effects" to "Balanced")),
            Choice("aggressive", "Aggressive", mapOf(P + "lower_resolution_for_effects" to "Aggressive")),
        ), lighter = "off", better = "off")

    val FILTERING = Setting("filtering", "Texture filtering",
        "Auto is what each game asks for. Nearest keeps pixels sharp in 2D games; Linear smooths everything.",
        listOf(
            Choice("auto", "Auto", mapOf(P + "texture_filtering" to "Auto")),
            Choice("best", "Auto, best quality", mapOf(P + "texture_filtering" to "Auto max quality")),
            Choice("nearest", "Nearest", mapOf(P + "texture_filtering" to "Nearest")),
            Choice("linear", "Linear", mapOf(P + "texture_filtering" to "Linear")),
        ), lighter = "auto", better = "best")

    val ANISOTROPIC = Setting("anisotropic", "Anisotropic filtering",
        "Keeps floors and walls sharp in the distance.",
        listOf(
            Choice("4x", "4x", mapOf(P + "texture_anisotropic_filtering" to "4x")),
            Choice("off", "Off", mapOf(P + "texture_anisotropic_filtering" to "disabled")),
            Choice("16x", "16x", mapOf(P + "texture_anisotropic_filtering" to "16x")),
        ), lighter = "off", better = "16x")

    val UPSCALING = Setting("upscaling", "Texture upscaling",
        "Redraws the game's textures bigger (xBRZ). Heavy on the processor: it can stutter as new places load.",
        listOf(
            Choice("off", "Off", mapOf(P + "texture_scaling_level" to "disabled")),
            Choice("2x", "2x", mapOf(P + "texture_scaling_level" to "2x")),
            Choice("3x", "3x", mapOf(P + "texture_scaling_level" to "3x")),
        ), lighter = "off", better = "off")

    val CPU = Setting("cpu", "PSP processor speed",
        "Faster takes away some games' own slowdown. It needs a faster device, and a few games misbehave.",
        listOf(
            Choice("auto", "What the game asks for", mapOf(P + "locked_cpu_speed" to "disabled")),
            Choice("333", "333 MHz (PSP's fastest)", mapOf(P + "locked_cpu_speed" to "333MHz")),
            Choice("444", "444 MHz", mapOf(P + "locked_cpu_speed" to "444MHz")),
            Choice("666", "666 MHz", mapOf(P + "locked_cpu_speed" to "666MHz")),
        ), lighter = "auto", better = "auto", restart = true)

    val CONFIRM = Setting("confirm", "Confirm button",
        "The button that says yes in the PSP's own windows (saving, messages). Japanese PSPs used Circle.",
        listOf(
            Choice("cross", "Cross", mapOf(P + "button_preference" to "Cross")),
            Choice("circle", "Circle", mapOf(P + "button_preference" to "Circle")),
        ), lighter = "cross", better = "cross", restart = true)

    /** PPSSPP's names for the PSP's languages, by the device's language code. */
    private val LANGUAGES = linkedMapOf("en" to "English", "es" to "Spanish", "fr" to "French", "de" to "German", "it" to "Italian",
        "pt" to "Portuguese", "nl" to "Dutch", "ru" to "Russian", "ja" to "Japanese", "ko" to "Korean",
        "zh-Hans" to "Chinese Simplified", "zh-Hant" to "Chinese Traditional")

    val LANGUAGE = Setting("language", "PSP language",
        "The language the PSP is set to: games with several languages start in it.",
        listOf(Choice("auto", "The device's", emptyMap())) +
            LANGUAGES.map { (id, name) -> Choice(id, name, mapOf(P + "language" to name)) },
        lighter = "auto", better = "auto", restart = true)

    /** The picture and speed settings, then the PSP's own. In the order Settings and the quick menu list them. */
    val PICTURE = listOf(RESOLUTION, FRAMESKIP, BUFFER, EFFECTS, EFFECTS_SIZE, FILTERING, ANISOTROPIC, UPSCALING, CPU)
    val SYSTEM = listOf(CONFIRM, LANGUAGE)
    val ALL = PICTURE + SYSTEM

    /** PPSSPP's name for the language of a device set to [language] ("es") with [script] ("Hant") in [country] ("TW"). */
    fun languageFor(language: String, script: String = "", country: String = ""): String {
        val code = if (language != "zh") language
            else if (script == "Hant" || (script.isEmpty() && country in setOf("TW", "HK", "MO"))) "zh-Hant" else "zh-Hans"
        return LANGUAGES[code] ?: "English"
    }

    private fun prefs(context: Context) = context.getSharedPreferences("psp_performance", Context.MODE_PRIVATE)

    fun current(context: Context, setting: Setting): Choice {
        val id = prefs(context).getString(setting.id, null)
        return setting.choices.firstOrNull { it.id == id } ?: setting.default
    }

    fun set(context: Context, setting: Setting, choice: Choice) {
        prefs(context).edit().putString(setting.id, choice.id).apply()
        apply(context)
    }

    /** The picture and speed settings only: the language and confirm button are the player's, whatever the device. */
    fun preset(context: Context, lighter: Boolean) {
        val editor = prefs(context).edit()
        for (setting in PICTURE) editor.putString(setting.id, if (lighter) setting.lighter else setting.better)
        editor.apply()
        apply(context)
    }

    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
        apply(context)
    }

    /** Hands every setting to the core: before a game starts, and whenever one changes. */
    fun apply(context: Context) {
        if (NativeLibs.loaded != Console.PSP) return
        val locale = context.resources.configuration.locales[0]
        NativeCore.setOption(P + "language", languageFor(locale.language, locale.script, locale.country))
        for (setting in ALL) current(context, setting).options.forEach { (key, value) -> NativeCore.setOption(key, value) }
    }

    fun summary(context: Context): String =
        "PPSSPP · ${current(context, RESOLUTION).label} · frameskip ${current(context, FRAMESKIP).label.lowercase()}"

    /** The quick menu's PSP page: every setting with its value, "(on restart)" on those that wait for the next start. */
    fun showMenu(context: Context, onClosed: () -> Unit = {}) {
        val rows = ArrayList<Pair<String, () -> Unit>>()
        for (setting in ALL) {
            rows += "${setting.title}: ${current(context, setting).label}${if (setting.restart) "  (on restart)" else ""}" to
                { showSetting(context, setting, onClosed) }
        }
        rows += "Preset: lighter on the device" to { preset(context, lighter = true); showMenu(context, onClosed) }
        rows += "Preset: sharper picture" to { preset(context, lighter = false); showMenu(context, onClosed) }
        rows += "Back to defaults" to { reset(context); showMenu(context, onClosed) }
        rows += "Done" to onClosed
        PixelMenuDialog(context, "PSP picture and performance", rows).apply { setOnCancelListener { onClosed() } }.show()
    }

    private fun showSetting(context: Context, setting: Setting, onClosed: () -> Unit) {
        val now = current(context, setting)
        val rows = setting.choices.map { choice ->
            (if (choice == now) "▶ ${choice.label}" else choice.label) to {
                set(context, setting, choice)
                if (setting.restart && choice != now) {
                    android.widget.Toast.makeText(context, "${setting.title} changes when the game starts again.", android.widget.Toast.LENGTH_LONG).show()
                }
                showMenu(context, onClosed)
            }
        }
        PixelMenuDialog(context, setting.title, rows, focusIndex = setting.choices.indexOf(now).coerceAtLeast(0))
            .apply { setOnCancelListener { showMenu(context, onClosed) } }
            .show()
    }
}
