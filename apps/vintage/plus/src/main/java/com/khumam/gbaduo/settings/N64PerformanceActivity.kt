package com.khumam.gbaduo.settings

import com.khumam.gbaduo.R
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.n64.N64Settings
import com.khumam.gbaduo.n64.N64Textures
import com.khumam.gbaduo.player.PixelMenuDialog

/**
 * Settings > N64 graphics and controls: the renderer first, then only the settings that renderer uses, the
 * controller ones, and the presets. The same settings are in the quick menu in game.
 */
class N64PerformanceActivity : PixelPage() {

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        page("N64 graphics and controls")
        val parallel = N64Settings.renderer(this) == "parallel"
        val first = card(N64Settings.RENDERER, Pixel.YELLOW)
        note(if (parallel) "ParaLLEl-RDP draws like the real N64 on Vulkan, as Gopher64 does: fast and accurate. It can't load texture packs."
            else "GLideN64 is older and less exact, but it can load texture packs and draw at a set resolution.")
        for (setting in N64Settings.shown(this)) {
            if (setting == N64Settings.RENDERER || setting.renderer == null) continue
            card(setting, Pixel.MINT)
        }
        menuCard(R.drawable.ic_folders, Pixel.CORAL, "Texture packs",
            if (parallel) "Need Renderer: GLideN64. ${packsSummary()}" else packsSummary()) {
            N64TexturesActivity.open(this, N64Textures.lastGame(this))
        }
        for (setting in N64Settings.shown(this)) if (setting.renderer == null && setting != N64Settings.RENDERER) card(setting, Pixel.PURPLE_LIGHT)
        menuCard(R.drawable.ic_settings, Pixel.MINT, "Preset: lighter on the tablet",
            "ParaLLEl-RDP at 1x and the lightest GLideN64 settings.") { N64Settings.preset(this, lighter = true); render() }
        menuCard(R.drawable.ic_settings, Pixel.YELLOW, "Preset: sharpest picture",
            "ParaLLEl-RDP at 4x and the sharpest GLideN64 settings. Needs a fast tablet.") { N64Settings.preset(this, lighter = false); render() }
        menuCard(R.drawable.ic_settings, Pixel.CORAL, "Back to defaults", "ParaLLEl-RDP at 2x, as the app starts.") {
            N64Settings.reset(this); render()
        }
        note("Settings marked \"on restart\" change when the game starts again.")
        focusFirst(first)
    }

    private fun card(setting: N64Settings.Setting, tile: Int) =
        menuCard(R.drawable.ic_settings, tile, setting.shortTitle,
            "${N64Settings.current(this, setting).label}${if (setting.restart) " (on restart)" else ""}. ${setting.help}") { choose(setting) }.first

    private fun packsSummary(): String {
        val packs = N64Textures.installed(this)
        return if (packs.isEmpty()) "None added yet." else packs.joinToString(", ") { "${it.name} (${it.bytes / (1024 * 1024)} MB)" }
    }

    private fun choose(setting: N64Settings.Setting) {
        val now = N64Settings.current(this, setting)
        val rows = setting.choices.map { choice ->
            (if (choice == now) "▶ ${choice.label}" else choice.label) to { N64Settings.set(this, setting, choice); render() }
        }
        PixelMenuDialog(this, setting.shortTitle, rows, focusIndex = setting.choices.indexOf(now).coerceAtLeast(0)).show()
    }
}
