package com.khumam.gbaduo.settings

import android.os.Bundle
import android.view.KeyEvent
import android.widget.TextView
import com.khumam.gbaduo.R
import com.khumam.gbaduo.controls.Binding
import com.khumam.gbaduo.controls.Change
import com.khumam.gbaduo.controls.ControlPrefs
import com.khumam.gbaduo.controls.ControlScheme
import com.khumam.gbaduo.controls.KeyCapture
import com.khumam.gbaduo.controls.KeyNames
import com.khumam.gbaduo.controls.Refusal
import com.khumam.gbaduo.controls.Target
import com.khumam.gbaduo.library.ui.Pixel
import android.view.ViewGroup

/** Settings > Controller > Button mapping: which built-in buttons press each game button: one, or any of several. */
class ButtonMappingActivity : CapturePage() {

    private lateinit var scheme: ControlScheme
    private val values = mutableMapOf<Int, TextView>()
    /** Set when editing a console's own profile; null is the global setup. */
    private val console by lazy { com.khumam.gbaduo.emu.Console.byId(intent.getStringExtra(ControllerActivity.EXTRA_CONSOLE)) }
    /** Set when editing a controller's own setup; null is Any controller. */
    private val pad by lazy { intent.getStringExtra(ControllerActivity.EXTRA_PAD) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(ControllerActivity.titleFor(this, R.string.controls_buttons_title, console, pad), listOf("▲ ▼" to "Choose", "A" to "Change", "X" to "Add another", "B" to "Back"))
        // Results show here (and as a toast); the "press a button" prompt is a modal.
        addStatus(top = 0)
        scheme = console?.let { ControlPrefs.loadOwn(this, it, pad) } ?: ControlPrefs.loadGlobal(this, pad)

        note(getString(R.string.controls_add_note), top = 8)
        var first: android.view.View? = null
        for (bit in scheme.listedButtons) {
            val (card, value) = menuCard(R.drawable.ic_settings, Pixel.YELLOW,
                KeyNames.gameButton(bit, console), KeyNames.anyOf(scheme.keysFor(bit))) { change(bit) }
            card.setOnLongClickListener { change(bit, add = true); true }
            card.setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BUTTON_X && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    change(bit, add = true)
                    true
                } else {
                    false
                }
            }
            values[bit] = value
            if (first == null) first = card
        }
        content.addView(button(getString(R.string.controls_reset), Pixel.WHITE_SOFT) { reset() },
            spaced(20, ViewGroup.LayoutParams.WRAP_CONTENT))
        focusFirst(first!!)
    }

    private fun render() {
        for ((bit, view) in values) view.text = KeyNames.anyOf(scheme.keysFor(bit))
    }

    /** [add] keeps the buttons it has. */
    private fun change(bit: Int, add: Boolean = false) {
        val name = KeyNames.gameButton(bit, console)
        val what = if (add) getString(R.string.controls_add_what, name, KeyNames.anyOf(scheme.keysFor(bit))) else name
        beginCapture(KeyCapture(scheme.hotkeyButton, allowCombo = false), what) { binding ->
            val key = (binding as? Binding.Single)?.keyCode ?: return@beginCapture
            when (val result = if (add) scheme.addButton(bit, key) else scheme.assignButton(bit, key)) {
                is Change.Done -> {
                    scheme = result.scheme
                    ControlPrefs.save(this, scheme, console, pad)
                    render()
                    result.moved?.let { moved ->
                        val target = when (val to = moved.to) {
                            is Target.Button -> KeyNames.gameButton(to.bit, console)
                            is Target.Action -> getString(to.action.labelRes())
                        }
                        showStatus(movedText(moved, target))
                    }
                }
                is Change.Refused -> showStatus(
                    when (result.reason) {
                        Refusal.BACK_KEY -> getString(R.string.controls_refused_back)
                        Refusal.WOULD_LEAVE_BUTTON_EMPTY -> getString(R.string.controls_refused_empty, KeyNames.name(key),
                            scheme.gameBitFor(key)?.let { KeyNames.gameButton(it, console) } ?: "")
                        else -> getString(R.string.controls_refused_hotkey)
                    },
                    error = true,
                )
            }
        }
    }

    private fun reset() {
        scheme = scheme.withDefaultButtons(console)
        ControlPrefs.save(this, scheme, console, pad)
        render()
        showStatus(getString(R.string.controls_reset_done))
    }
}
