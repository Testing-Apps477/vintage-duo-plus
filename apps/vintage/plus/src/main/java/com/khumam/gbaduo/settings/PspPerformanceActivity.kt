package com.khumam.gbaduo.settings

import com.khumam.gbaduo.R
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.player.PixelMenuDialog
import com.khumam.gbaduo.psp.PspSettings

/**
 * Settings > PSP picture and performance: the picture and speed settings, the PSP's own (its language and confirm
 * button), and the presets. The same settings are in the quick menu in game.
 */
class PspPerformanceActivity : PixelPage() {

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        page("PSP picture and performance")
        val first = PspSettings.PICTURE.map { card(it, if (it == PspSettings.RESOLUTION) Pixel.YELLOW else Pixel.MINT) }.first()
        PspSettings.SYSTEM.forEach { card(it, Pixel.PURPLE_LIGHT) }
        menuCard(R.drawable.ic_settings, Pixel.MINT, "Preset: lighter on the device",
            "The PSP's own resolution, frameskip when needed.") { PspSettings.preset(this, lighter = true); render() }
        menuCard(R.drawable.ic_settings, Pixel.YELLOW, "Preset: sharper picture",
            "3x resolution and the best filtering. Needs a fast device.") { PspSettings.preset(this, lighter = false); render() }
        menuCard(R.drawable.ic_settings, Pixel.CORAL, "Back to defaults", "2x resolution, as the app starts.") {
            PspSettings.reset(this); render()
        }
        note("No BIOS or firmware is needed. Settings marked \"on restart\" change when the game starts again.")
        focusFirst(first)
    }

    private fun card(setting: PspSettings.Setting, tile: Int) =
        menuCard(R.drawable.ic_settings, tile, setting.title,
            "${PspSettings.current(this, setting).label}${if (setting.restart) " (on restart)" else ""}. ${setting.help}") { choose(setting) }.first

    private fun choose(setting: PspSettings.Setting) {
        val now = PspSettings.current(this, setting)
        val rows = setting.choices.map { choice ->
            (if (choice == now) "▶ ${choice.label}" else choice.label) to { PspSettings.set(this, setting, choice); render() }
        }
        PixelMenuDialog(this, setting.title, rows, focusIndex = setting.choices.indexOf(now).coerceAtLeast(0)).show()
    }
}
