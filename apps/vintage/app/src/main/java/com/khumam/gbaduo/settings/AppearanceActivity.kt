package com.khumam.gbaduo.settings

import android.os.Bundle
import android.widget.TextView
import com.khumam.gbaduo.R
import com.khumam.gbaduo.library.ui.AppTheme
import com.khumam.gbaduo.library.ui.Appearance
import com.khumam.gbaduo.library.ui.LibraryLayout
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.player.PixelMenuDialog

/** Settings > Appearance: the colour theme, the page background and how the library lays out the games. */
class AppearanceActivity : PixelPage() {

    private lateinit var layoutSummary: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(getString(R.string.appearance_title))
        val (theme, _) = menuCard(R.drawable.ic_settings, Pixel.YELLOW, getString(R.string.appearance_theme), Pixel.theme.name) { pickTheme() }
        menuCard(R.drawable.ic_settings, Pixel.MINT, getString(R.string.appearance_background),
            getString(if (Pixel.plainBackground) R.string.appearance_background_plain else R.string.appearance_background_grid)) {
            Appearance.setPlainBackground(this, !Pixel.plainBackground)
            recreate()
        }
        layoutSummary = menuCard(R.drawable.ic_settings, Pixel.CORAL, getString(R.string.appearance_layout), "") { pickLayout() }.second
        renderLayout()
        note(getString(R.string.appearance_note), top = 6)
        focusFirst(theme)
    }

    private fun renderLayout() {
        layoutSummary.text = Appearance.layout(this).label
    }

    private fun pickTheme() {
        val themes = AppTheme.ALL
        val current = themes.indexOf(Pixel.theme).coerceAtLeast(0)
        val rows = themes.mapIndexed { index, t ->
            (if (index == current) "▶ ${t.name}" else t.name) to {
                if (t != Pixel.theme) {
                    Appearance.setTheme(this, t)
                    recreate()
                }
            }
        }
        PixelMenuDialog(this, getString(R.string.appearance_theme), rows, focusIndex = current).show()
    }

    private fun pickLayout() {
        val layouts = LibraryLayout.entries
        val current = layouts.indexOf(Appearance.layout(this)).coerceAtLeast(0)
        val rows = layouts.mapIndexed { index, l ->
            (if (index == current) "▶ ${l.label}" else l.label) to {
                Appearance.setLayout(this, l)
                renderLayout()
            }
        }
        PixelMenuDialog(this, getString(R.string.appearance_layout), rows, focusIndex = current).show()
    }
}
