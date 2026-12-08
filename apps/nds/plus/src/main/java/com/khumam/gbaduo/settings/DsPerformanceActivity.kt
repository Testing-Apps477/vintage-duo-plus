package com.khumam.gbaduo.settings

import android.os.Bundle
import com.khumam.gbaduo.R
import com.khumam.gbaduo.ds.DsSettings
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.player.PixelMenuDialog

/** Settings > DS picture: the 3D resolution. The same setting is in the quick menu in game. */
class DsPerformanceActivity : PixelPage() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    private fun render() {
        page("DS picture")
        var first: android.view.View? = null
        for (setting in DsSettings.ALL) {
            val card = menuCard(R.drawable.ic_settings, Pixel.PURPLE_LIGHT, setting.title,
                "${DsSettings.current(this, setting).label}. ${setting.help}") { choose(setting) }.first
            if (first == null) first = card
        }
        menuCard(R.drawable.ic_settings, Pixel.CORAL, "Back to default", "The DS's own resolution.") {
            DsSettings.reset(this); render()
        }
        note("Up to 8x is offered; 6x and 8x need a very fast tablet. Settings > Shader works on DS games too.")
        first?.let { focusFirst(it) }
    }

    private fun choose(setting: DsSettings.Setting) {
        val now = DsSettings.current(this, setting)
        val rows = setting.choices.map { choice ->
            (if (choice == now) "▶ ${choice.label}" else choice.label) to { DsSettings.set(this, setting, choice); render() }
        }
        PixelMenuDialog(this, setting.title, rows, focusIndex = setting.choices.indexOf(now).coerceAtLeast(0)).show()
    }
}
