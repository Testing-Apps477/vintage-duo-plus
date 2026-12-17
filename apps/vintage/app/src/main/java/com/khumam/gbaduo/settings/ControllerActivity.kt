package com.khumam.gbaduo.settings

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import com.khumam.gbaduo.R
import com.khumam.gbaduo.controls.ControlPrefs
import com.khumam.gbaduo.controls.KeyCapture
import com.khumam.gbaduo.controls.PadProfiles
import com.khumam.gbaduo.controls.TouchControlsSettings
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.player.PixelMenuDialog

/**
 * Settings > Controller: which controller to set up (Any controller, or one with a setup of its own), which profile
 * of it to edit (the global setup, or a console's own), then Button mapping and Hotkeys for it. A console with no
 * profile of its own plays with the global setup; a controller with no setup of its own plays with Any controller's.
 */
class ControllerActivity : CapturePage() {

    /** The profile being edited: null is the global setup. */
    private var editing: Console? = null
    /** The controller being set up: null is Any controller. */
    private var pad: String? = null
    private lateinit var padSummary: TextView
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
        pad = savedInstanceState?.getString(EXTRA_PAD)
        page(getString(R.string.controls_title))
        val (padCard, padText) = menuCard(R.drawable.ic_settings, Pixel.MINT, getString(R.string.controls_pad_title), "") { pickPad() }
        padSummary = padText
        note(getString(R.string.controls_pad_note), top = 6)
        addStatus(top = 6)
        val (_, profileText) = menuCard(R.drawable.ic_settings, Pixel.LAVENDER,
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
        focusFirst(padCard)
    }

    override fun onResume() {
        super.onResume()
        // A controller's setup may have been deleted, or its name learned, while away.
        if (pad?.let { ControlPrefs.hasPad(this, it) } == false) pad = null
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_CONSOLE, editing?.id)
        outState.putString(EXTRA_PAD, pad)
    }

    private fun open(page: Class<*>) {
        startActivity(Intent(this, page).putExtra(EXTRA_CONSOLE, editing?.id).putExtra(EXTRA_PAD, pad))
    }

    private fun render() {
        if (!::padSummary.isInitialized) return
        padSummary.text = pad?.let { getString(R.string.controls_pad_own, PadProfiles.name(this, it)) } ?: getString(R.string.controls_pad_any)
        val console = editing
        profileSummary.text = console?.let { profileName(it) } ?: getString(R.string.controls_profile_global)
        ownCard.visibility = if (console == null) View.GONE else View.VISIBLE
        val own = console != null && ControlPrefs.hasOwn(this, console, pad)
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
        getString(if (ControlPrefs.hasOwn(this, console, pad)) R.string.controls_profile_own else R.string.controls_profile_uses_global, console.label)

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
        if (!ControlPrefs.hasOwn(this, console, pad)) {
            ControlPrefs.startOwn(this, console, pad)
            render()
            return
        }
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.controls_own_drop, console.label))
            .setPositiveButton(R.string.controls_use_global) { _, _ ->
                ControlPrefs.dropOwn(this, console, pad)
                render()
            }
            .setNegativeButton(R.string.controls_cancel, null)
            .show()
    }

    /** Any controller, then the controllers connected now, then the ones remembered; a new one by a press; delete. */
    private fun pickPad() {
        val pads = PadProfiles.list(this)
        val rows = mutableListOf<Pair<String, () -> Unit>>()
        rows += mark(getString(R.string.controls_pad_any_row), pad == null) to { choosePad(null) }
        for (p in pads) {
            val state = getString(if (p.connected) R.string.controls_pad_connected else R.string.controls_pad_away)
            val label = getString(if (ControlPrefs.hasPad(this, p.id)) R.string.controls_pad_row_own else R.string.controls_pad_row_any, p.name, state)
            rows += mark((if (p.connected) "● " else "○ ") + label, p.id == pad) to { choosePad(p.id) }
        }
        rows += getString(R.string.controls_pad_new) to ::captureNewPad
        pad?.let { current -> rows += getString(R.string.controls_pad_delete) to { deletePad(current) } }
        val focus = if (pad == null) 0 else pads.indexOfFirst { it.id == pad } + 1
        PixelMenuDialog(this, getString(R.string.controls_pad_title), rows, focusIndex = focus.coerceAtLeast(0)).show()
    }

    private fun mark(label: String, current: Boolean) = if (current) "▶ $label" else label

    /** Picking a controller with no setup of its own gives it one, copied from Any controller's. */
    private fun choosePad(id: String?) {
        if (id != null && !ControlPrefs.hasPad(this, id)) {
            ControlPrefs.startPad(this, id)
            showStatus(getString(R.string.controls_pad_started, PadProfiles.name(this, id)))
        }
        pad = id
        render()
    }

    private fun captureNewPad() {
        capturedDevice = null
        beginCapture(KeyCapture(null, allowCombo = false), getString(R.string.controls_pad_new_what)) { binding ->
            if (binding == null) return@beginCapture
            val id = capturedDevice?.let { PadProfiles.remember(this, it) }
            if (id == null) showStatus(getString(R.string.controls_pad_not_pad), error = true) else choosePad(id)
        }
    }

    private fun deletePad(id: String) {
        val name = PadProfiles.name(this, id)
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.controls_pad_delete_ask, name))
            .setPositiveButton(R.string.controls_pad_delete_yes) { _, _ ->
                ControlPrefs.dropPad(this, id)
                PadProfiles.forget(this, id)
                pad = null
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

        /** A controller's [PadProfiles] id: the pages edit that controller's own setup instead of Any controller's. */
        const val EXTRA_PAD = "pad"

        /** "Hotkeys" for the global setup, "Hotkeys · DS" for a console's own, then the controller's name if it has its own. */
        fun titleFor(context: Context, title: Int, console: Console?, pad: String? = null): String =
            context.getString(title) + (console?.let { " · ${it.label}" } ?: "") +
                (pad?.let { " · ${PadProfiles.name(context, it)}" } ?: "")
    }
}
