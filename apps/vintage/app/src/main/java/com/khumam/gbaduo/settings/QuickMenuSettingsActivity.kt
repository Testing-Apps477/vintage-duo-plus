package com.khumam.gbaduo.settings

import android.os.Bundle
import android.view.ViewGroup
import android.widget.TextView
import com.khumam.gbaduo.R
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.player.QuickMenuItem
import com.khumam.gbaduo.player.QuickMenuItems

/** Settings > Quick menu: which rows the in-game quick menu shows. Resume and Quit always do. */
class QuickMenuSettingsActivity : PixelPage() {

    private val summaries = mutableMapOf<QuickMenuItem, TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(getString(R.string.quick_menu_settings_title))
        note(getString(R.string.quick_menu_settings_note), top = 0)
        var first: android.view.View? = null
        for (item in QuickMenuItem.entries) {
            val (card, summary) = menuCard(R.drawable.ic_settings, Pixel.MINT, item.label, "") {
                QuickMenuItems.setShown(this, item, !QuickMenuItems.shown(this, item))
                render()
            }
            summaries[item] = summary
            if (first == null) first = card
        }
        content.addView(button(getString(R.string.quick_menu_settings_reset), Pixel.WHITE_SOFT) {
            QuickMenuItems.reset(this)
            render()
        }, spaced(20, ViewGroup.LayoutParams.WRAP_CONTENT))
        render()
        focusFirst(first!!)
    }

    private fun render() {
        for ((item, view) in summaries) {
            view.text = getString(if (QuickMenuItems.shown(this, item)) R.string.quick_menu_item_shown else R.string.quick_menu_item_hidden)
        }
    }
}
