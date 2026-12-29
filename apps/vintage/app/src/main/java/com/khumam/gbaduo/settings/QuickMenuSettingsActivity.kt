package com.khumam.gbaduo.settings

import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.TextView
import com.khumam.gbaduo.R
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.player.QuickMenuItem
import com.khumam.gbaduo.player.QuickMenuItems

/** Settings > Quick menu: the consoles, and for each which rows the in-game quick menu shows. Resume and Quit always do. */
class QuickMenuSettingsActivity : PixelPage() {

    /** What puts each card's line right. */
    private val render = mutableListOf<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val console = Console.byId(intent.getStringExtra(EXTRA_CONSOLE))
        val cards = if (console == null) consoles() else rows(console)
        focusFirst(cards.first())
    }

    override fun onResume() {
        super.onResume()
        render.forEach { it() }
    }

    private fun consoles(): List<android.view.View> {
        page(getString(R.string.quick_menu_settings_title))
        note(getString(R.string.quick_menu_settings_consoles_note), top = 0)
        return Console.entries.map { console ->
            card(QuickMenuItems.name(console), {
                val hidden = QuickMenuItem.of(console).count { !QuickMenuItems.shown(this, console, it) }
                if (hidden == 0) getString(R.string.quick_menu_settings_all) else getString(R.string.quick_menu_settings_count, hidden)
            }) { startActivity(Intent(this, QuickMenuSettingsActivity::class.java).putExtra(EXTRA_CONSOLE, console.id)) }
        }
    }

    private fun rows(console: Console): List<android.view.View> {
        page(getString(R.string.quick_menu_settings_for, QuickMenuItems.name(console)))
        note(getString(R.string.quick_menu_settings_note), top = 0)
        val cards = QuickMenuItem.of(console).map { item ->
            card(item.label, {
                getString(if (QuickMenuItems.shown(this, console, item)) R.string.quick_menu_item_shown else R.string.quick_menu_item_hidden)
            }) {
                QuickMenuItems.setShown(this, console, listOf(item), !QuickMenuItems.shown(this, console, item))
                render.forEach { it() }
            }
        }
        content.addView(button(getString(R.string.quick_menu_settings_reset), Pixel.WHITE_SOFT) {
            QuickMenuItems.reset(this, console)
            render.forEach { it() }
        }, spaced(20, ViewGroup.LayoutParams.WRAP_CONTENT))
        return cards
    }

    private fun card(title: String, summary: () -> String, onClick: () -> Unit): android.view.View {
        val (card, line: TextView) = menuCard(R.drawable.ic_settings, Pixel.MINT, title, "") { onClick() }
        render += { line.text = summary() }
        return card
    }

    private companion object { const val EXTRA_CONSOLE = "console" }
}
