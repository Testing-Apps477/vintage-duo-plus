package com.khumam.gbaduo.settings

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import com.khumam.gbaduo.R
import com.khumam.gbaduo.controls.ControlPrefs
import com.khumam.gbaduo.controls.TouchControlsSettings
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.player.PixelMenuDialog

/**
 * Settings > Controller: which profile to edit (the global setup, or a console's own), then Button mapping and
 * Hotkeys for it. A console with no profile of its own plays with the global setup.
 */
class ControllerActivity : PixelPage() {

    /** The profile being edited: null is the global setup. */
    private var editing: Console? = null
    private lateinit var profileSummary: TextView
    private lateinit var ownCard: View
    private lateinit var ownSummary: TextView
    private lateinit var buttonsCard: View
    private lateinit var hotkeysCard: View
    private lateinit var globalNote: TextView
    private lateinit var touchSummary: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        editing = Console.byId(savedInstanceState?.getString(EXTRA_CONSOLE))
        page(getString(R.string.controls_title))
        val (profile, profileText) = menuCard(R.drawable.ic_settings, Pixel.LAVENDER,
            getString(R.string.controls_profile_title), "") { pickProfile() }
        profileSummary = profileText
        menuCard(R.drawable.ic_settings, Pixel.PINK, "", "") { toggleOwn() }.let { (card, text) ->
            ownCard = card
            ownSummary = text
        }
        globalNote = note("", top = 6)
        buttonsCard = menuCard(R.drawable.ic_settings, Pixel.YELLOW,
            getString(R.string.controls_buttons_title), getString(R.string.controls_buttons_summary)) {
            open(ButtonMappingActivity::class.java)
        }.first
        hotkeysCard = menuCard(R.drawable.ic_settings, Pixel.MINT,
            getString(R.string.controls_hotkeys_title), getString(R.string.controls_hotkeys_summary)) {
            open(HotkeysActivity::class.java)
        }.first
        touchSummary = menuCard(R.drawable.ic_settings, Pixel.CORAL, getString(R.string.controls_touch_title), "") {
            TouchControlsSettings.setEnabled(this, !TouchControlsSettings.enabled(this))
            renderTouch()
        }.second
        renderTouch()
        note(getString(R.string.controls_touch_note), top = 6)
        render()
        focusFirst(profile)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_CONSOLE, editing?.id)
    }

    private fun open(page: Class<*>) {
        startActivity(Intent(this, page).putExtra(EXTRA_CONSOLE, editing?.id))
    }

    private fun render() {
        val console = editing
        profileSummary.text = console?.let { profileName(it) } ?: getString(R.string.controls_profile_global)
        ownCard.visibility = if (console == null) View.GONE else View.VISIBLE
        val own = console != null && ControlPrefs.hasOwn(this, console)
        if (console != null) {
            ownCard.findViewWithTag<TextView>(PixelPage.TITLE_TAG)?.text = getString(R.string.controls_own_title, console.label).uppercase()
            ownSummary.text = getString(if (own) R.string.controls_own_on else R.string.controls_own_off, console.label)
        }
        val editable = console == null || own
        buttonsCard.visibility = if (editable) View.VISIBLE else View.GONE
        hotkeysCard.visibility = if (editable) View.VISIBLE else View.GONE
        globalNote.text = if (console == null) getString(R.string.controls_global_note) else if (own) "" else getString(R.string.controls_uses_global, console.label)
        globalNote.visibility = if (globalNote.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun profileName(console: Console): String =
        getString(if (ControlPrefs.hasOwn(this, console)) R.string.controls_profile_own else R.string.controls_profile_uses_global, console.label)

    /** A list to pick from: the global setup, then each console. */
    private fun pickProfile() {
        val choices = listOf<Console?>(null) + Console.entries
        val current = choices.indexOf(editing).coerceAtLeast(0)
        val rows = choices.mapIndexed { index, console ->
            val label = console?.let { profileName(it) } ?: getString(R.string.controls_profile_global)
            (if (index == current) "▶ $label" else label) to {
                editing = console
                render()
            }
        }
        PixelMenuDialog(this, getString(R.string.controls_profile_title), rows, focusIndex = current).show()
    }

    private fun toggleOwn() {
        val console = editing ?: return
        if (!ControlPrefs.hasOwn(this, console)) {
            ControlPrefs.startOwn(this, console)
            render()
            return
        }
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.controls_own_drop, console.label))
            .setPositiveButton(R.string.controls_use_global) { _, _ ->
                ControlPrefs.dropOwn(this, console)
                render()
            }
            .setNegativeButton(R.string.controls_cancel, null)
            .show()
    }

    private fun renderTouch() {
        touchSummary.text = getString(if (TouchControlsSettings.enabled(this)) R.string.controls_touch_on else R.string.controls_touch_off)
    }

    companion object {
        /** A console's id: the pages edit that console's own profile instead of the global setup. */
        const val EXTRA_CONSOLE = "console"

        /** "Hotkeys" for the global setup, "Hotkeys · DS" for a console's own. */
        fun titleFor(context: Context, title: Int, console: Console?): String =
            context.getString(title) + (console?.let { " · ${it.label}" } ?: "")
    }
}
