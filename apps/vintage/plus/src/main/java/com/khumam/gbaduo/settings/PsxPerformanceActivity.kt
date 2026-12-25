package com.khumam.gbaduo.settings

import android.os.Bundle
import com.khumam.gbaduo.R
import com.khumam.gbaduo.disc.PsxSettings
import com.khumam.gbaduo.disc.PsxTextureDump
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.player.PixelMenuDialog

/**
 * Settings > PS1 performance: lighter on the tablet (frame skipping, underclocking, lighter sound) or a
 * better game (2x resolution, overclocking, best sound), and SwanStation's own settings. The same settings are in the quick menu in game.
 */
class PsxPerformanceActivity : PixelPage() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    private fun render() {
        page("PS1 performance")
        val first = menuCard(R.drawable.ic_settings, Pixel.MINT, "Lighter on the tablet",
            "Frame skipping when behind, lighter sound, hi-res downscaling: for when a game drops frames.") {
            PsxSettings.preset(this, lighter = true); render()
        }.first
        menuCard(R.drawable.ic_settings, Pixel.YELLOW, "Best picture and sound",
            "2x resolution, a little overclock, Gaussian sound and 24-bit movies. Needs a fast tablet.") {
            PsxSettings.preset(this, lighter = false); render()
        }
        for (setting in PsxSettings.ALL) {
            menuCard(R.drawable.ic_settings, Pixel.PURPLE_LIGHT, setting.title,
                "${PsxSettings.current(this, setting).label}. ${setting.help}") { choose(setting) }
        }
        menuCard(R.drawable.ic_save, Pixel.MINT, "Dump textures",
            if (PsxTextureDump.isOn(this)) "On. Pictures are saved to ${PsxTextureDump.place(this)}."
            else "Off. Saves the pictures a game draws with as PNG files while you play, for making custom textures.") {
            PsxTextureDump.set(this, !PsxTextureDump.isOn(this)); render()
        }
        menuCard(R.drawable.ic_settings, Pixel.CORAL, "Back to defaults", "Every setting, for both emulators, as it started.") {
            PsxSettings.reset(this); render()
        }
        note("Texture filtering and smoothing: Settings > Shader (its smoothing and upscaling filters) works on PS1 games too.")
        note("SwanStation is a second PS1 emulator, for HD texture packs and a sharper picture. Pick it for a game from the quick menu " +
            "while it runs: PS1 performance, then Emulator. These are its settings.", top = 24)
        for (setting in PsxSettings.SWANSTATION) {
            menuCard(R.drawable.ic_settings, Pixel.YELLOW, "SwanStation: ${setting.title}",
                "${PsxSettings.current(this, setting).label}. ${setting.help}") { choose(setting) }
        }
        focusFirst(first)
    }

    private fun choose(setting: PsxSettings.Setting) {
        val now = PsxSettings.current(this, setting)
        val rows = setting.choices.map { choice ->
            (if (choice == now) "▶ ${choice.label}" else choice.label) to { PsxSettings.set(this, setting, choice); render() }
        }
        PixelMenuDialog(this, setting.title, rows, focusIndex = setting.choices.indexOf(now).coerceAtLeast(0)).show()
    }
}
