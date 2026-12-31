package desktop

import androidx.compose.foundation.lazy.LazyListState
import com.khumam.gbaduo.emu.Console
import javax.swing.Timer

/**
 * The page for keys and controller buttons, in a game and in the library's settings, with the phone app's profiles: one for
 * all consoles, and one of its own for each console something was changed for. A controller can have the same of its own.
 */
class ControlsMenu(
    /** The running game's, or null in the settings. */
    playing: Console?,
    private val open: (MenuPage) -> Unit,
    private val back: () -> Unit,
    /** Hands the next key or button pressed to the action, or stops waiting for one; [open] forgets it too. */
    private val capture: (((key: Int?, button: Int?) -> Unit)?) -> Unit,
    /** Told after every change. */
    private val changed: () -> Unit = {},
) {
    private var pad: String? = Pad.device?.id?.takeIf(ControlSetups::hasPad)
    /** The profile shown: a console's, or the one for all. */
    private var console: Console? = playing
    private var hotkeys = true
    private var scroll = LazyListState()

    /** [note] is what the last change did. */
    fun show(row: Int = 0, note: String? = null) {
        val controls = Controls(console, pad)
        val lines = listOf(ControlLine("Controller", pad?.let(Pads::name) ?: "Any controller",
            help = Pad.device?.let { "${Pads.name(it.id)} is connected, and plays with ${if (ControlSetups.hasPad(it.id)) "its own setup" else "the setup for any controller"}." } ?: "No controller is connected.",
            pick = ::pickPad)) + (if (hotkeys) hotkeyLines(controls) else buttonLines(controls)) + profileLines(controls)
        open(ControlsPage(lines, row, back, console, hotkeys, note ?: about(),
            own = Console.entries.filter { ControlSetups.hasOwn(it, pad) }.toSet(), keyboard = pad == null, scroll,
            turn = { nextConsole, nextHotkeys -> console = nextConsole; hotkeys = nextHotkeys; scroll = LazyListState(); show() }))
    }

    private fun about(): String {
        val console = console ?: return "For every console without a profile of its own."
        return if (ControlSetups.hasOwn(console, pad)) "${console.label} has its own profile."
            else "${console.label} plays with the All profile. Change something here to give it its own."
    }

    /** A line for an input. Clearing one that is on nothing changes nothing, so it doesn't make a profile either. */
    private fun line(controls: Controls, input: Input, at: Int, group: String?, help: String? = null): ControlLine {
        fun done(note: String?) = show(at, note)
        val button = controls.onPad(input)
        val key = if (pad == null) controls.onKeyboard(input) else null
        return ControlLine(input.label, button, key, group, help, isInput = true,
            clear = if (button == null && key == null) null else { -> controls.clear(input); changed(); show(at) },
            add = if (input !in controls.gameInputs || button == null && key == null) null else { -> ask(controls, input, adding = true, done = ::done) }) { ask(controls, input, done = ::done) }
    }

    private fun buttonLines(controls: Controls): List<ControlLine> = controls.gameInputs.mapIndexed { i, input ->
        val group = if (input.stick >= 0) "Stick" else if (input.id in DIRECTIONS) "D-pad" else "Buttons"
        // The columns are too narrow for many.
        val all = listOfNotNull(controls.onPad(input), if (pad == null) controls.onKeyboard(input) else null).joinToString(" or ")
        line(controls, input, 1 + i, group, if (controls.hasSeveral(input)) "$all: any of them works. Changing it leaves only the new one." else if (console == null) "Buttons only some consoles have, like the PS1's L2 or the N64's C buttons, are under that console." else null)
    }

    private fun hotkeyLines(controls: Controls): List<ControlLine> {
        val hotkey = controls.hotkey
        val out = ArrayList<ControlLine>()
        out += ControlLine("Hotkey button", hotkey?.let(controls::name), "", "Hold this with another button",
            if (hotkey == null) "Pick a button to hold. Together with another one it can save, load, exit and more."
            else if (controls.forPad(hotkey).any { it in controls.gameInputs }) "Alone, ${controls.name(hotkey)} reaches the game when it is let go of." else null, isInput = true,
            clear = if (hotkey == null) null else { -> controls.setHotkey(null); changed(); show(1) }) { askHotkey(controls) }
        for ((group, inputs) in GROUPS) for (input in inputs) if (input in controls.hotkeyInputs) {
            out += line(controls, input, 1 + out.size, group,
                if (input in Controls.HOTKEY_ONLY) (if (hotkey == null) "On a controller this needs a hotkey button first." else "On a controller: ${controls.name(hotkey)} and another button, which may be one the game uses.") else null)
            if (input == Input.FAST_FORWARD) {
                val at = 1 + out.size
                out += ControlLine("Fast-forward works by", if (controls.fastForwardToggles) "Toggle" else "Hold", group = group) { controls.toggleFastForward(); changed(); show(at) }
            }
        }
        return out
    }

    private fun profileLines(controls: Controls): List<ControlLine> {
        val console = console
        if (console != null && !ControlSetups.hasOwn(console, pad)) return emptyList()
        val what = if (hotkeys) "hotkeys" else "buttons"
        return listOfNotNull(
            ControlLine("Reset these $what", group = "Profile") { if (hotkeys) controls.resetHotkeys() else controls.resetButtons(); changed(); show(0, "The $what are back to the defaults.") },
            console?.let { ControlLine("Use the All profile for ${it.label} again", group = "Profile") { askDrop(it) } })
    }

    private fun askDrop(console: Console): Unit = open(MenuPage("${console.label} profile", listOf(
        "Use the All profile" to { ControlSetups.dropOwn(console, pad); changed(); show() }, "Keep it" to { show() }), 1, { show() },
        "The buttons and hotkeys set for ${console.label} alone are forgotten."))

    private fun pickPad() {
        val here = Pad.connected.map { it.id }
        val ids = listOf<String?>(null) + Pads.all()
        fun choose(id: String?) {
            if (id != null && !ControlSetups.hasPad(id)) { ControlSetups.startPad(id); changed() }
            pad = id
            show()
        }
        val rows = ids.map { id ->
            (if (id == pad) "▶ " else "") + (if (id == null) "Any controller" else
                (if (id in here) "● " else "○ ") + Pads.name(id) + if (ControlSetups.hasPad(id)) ": its own setup" else "") to { choose(id) }
        }
        val remove = pad?.let { id -> "Forget the setup of ${Pads.name(id)}" to { askForget(id) } }
        open(MenuPage("Which controller?", rows + listOfNotNull(remove), ids.indexOf(pad), { show() },
            "● is connected. Pick a controller to give it a setup of its own, which comes back whenever it is connected."))
    }

    private fun askForget(id: String): Unit = open(MenuPage(Pads.name(id), listOf(
        "Forget its setup" to {
            ControlSetups.dropPad(id)
            if (Pad.connected.none { it.id == id }) Pads.forget(id)
            pad = null
            changed()
            show()
        }, "Keep it" to ::pickPad), 1, ::pickPad, "It then plays with the setup for any controller."))

    private fun askHotkey(controls: Controls) = press("Hotkey button", "Press a button on the controller. Wait a moment to leave it as it is.", { show(1, it) }) { _, button ->
        if (button == null) return@press false
        val dropped = controls.on(button)
        fun use() { controls.setHotkey(button); changed(); show(1) }
        if (dropped.isEmpty() || button == controls.hotkey) use()
        else open(MenuPage("Hotkey button", listOf("Use it" to ::use, "Cancel" to { show(1) }), 0, { show(1) },
            "${controls.name(button)} is set for ${dropped.joinToString(", ") { it.label }}. Make it the hotkey button and clear that?"))
        true
    }

    private fun ask(controls: Controls, input: Input, held: Boolean = false, adding: Boolean = false, done: (String?) -> Unit) {
        val hotkey = controls.hotkey?.takeIf { input in controls.hotkeyInputs }
        val how = when {
            adding -> (if (pad == null) "Press one more key or controller button for this" else "Press one more button on the controller for this") + ". The ones it has stay."
            held -> "${controls.name(hotkey!!)} + ... Now press the other button."
            else -> (if (pad == null) "Press a key or a controller button" else "Press a button on the controller") +
                if (hotkey != null) ", or ${controls.name(hotkey)} and then another button." else "."
        }
        press(input.label, how + " Wait a moment to leave it as it is.", done) { key, button ->
            if (button != null && button == hotkey && !held) { ask(controls, input, true, done = done); return@press true }
            if (button == null && (key == null || pad != null)) return@press false
            val note = when {
                adding -> if (button != null) controls.addPad(input, button) else controls.addKey(input, key!!)
                button != null -> controls.setPad(input, button, held)
                else -> controls.setKey(input, key!!)
            }
            changed()
            done(note)
            true
        }
    }

    /** Waits for a key or a button; [take] says whether it was one that will do. */
    private fun press(title: String, text: String, done: (String?) -> Unit, take: (key: Int?, button: Int?) -> Boolean) {
        // Every button is an answer here, so without a mouse the way out is to wait.
        val timer = Timer(6_000) { capture(null); done(null) }.apply { isRepeats = false }
        fun leave() { timer.stop(); done(null) }
        open(MenuPage(title, listOf("Leave it as it is" to ::leave), 0, ::leave, text))
        // The press that picked it is not the answer.
        fun wait(): Unit = capture { key, button -> if (take(key, button)) timer.stop() else wait() }
        wait()
        timer.start()
    }

    private companion object {
        val DIRECTIONS = setOf("up", "down", "left", "right")
        val GROUPS = listOf(
            "Save states" to listOf(Input.SAVE, Input.LOAD, Input.NEXT_SLOT, Input.PREVIOUS_SLOT),
            "Speed" to listOf(Input.FAST_FORWARD, Input.REWIND, Input.SIXTY_FPS),
            "Companion" to listOf(Input.COMPANION, Input.COMPANION_BESIDE, Input.COMPANION_BELOW),
            "Game" to listOf(Input.MENU, Input.CHEATS, Input.ACHIEVEMENTS, Input.EXIT))
    }
}
