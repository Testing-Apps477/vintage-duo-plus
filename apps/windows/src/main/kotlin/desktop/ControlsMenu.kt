package desktop

import com.khumam.gbaduo.emu.Console
import javax.swing.Timer

/**
 * The pages for keys and controller buttons, in a game and in the library's settings, as the phone app's Controller page has
 * them: which controller is set up (any, or one with a setup of its own), and which consoles (every one, or one with its own).
 */
class ControlsMenu(
    /** The running game's, or null in the settings. */
    private val playing: Console?,
    private val open: (MenuPage) -> Unit,
    private val back: () -> Unit,
    /** Hands the next key or button pressed to the action, or stops waiting for one; [open] forgets it too. */
    private val capture: (((key: Int?, button: Int?) -> Unit)?) -> Unit,
    /** Told after every change. */
    private val changed: () -> Unit = {},
) {
    private var pad: String? = Pad.device?.id?.takeIf(ControlSetups::hasPad)
    private var console: Console? = playing?.takeIf { ControlSetups.hasOwn(it, pad) }

    private fun padName() = pad?.let(Pads::name) ?: "any controller"
    private fun consoleName() = console?.label ?: "every console"

    fun show(row: Int = 0) {
        val console = console
        val own = console != null && ControlSetups.hasOwn(console, pad)
        val rows = ArrayList<Pair<String, () -> Unit>>()
        rows += "Controller: ${padName()}" to ::pickPad
        rows += "Consoles: ${consoleName()}" to ::pickConsole
        if (console != null) rows += "${console.label} has its own buttons and hotkeys: ${if (own) "yes" else "no"}" to {
            if (own) askDrop(console) else { ControlSetups.startOwn(console, pad); changed(); show(2) }
        }
        if (console == null || own) {
            rows += "Button mapping" to { buttons() }
            rows += "Hotkeys" to { hotkeys() }
        }
        rows += "Back" to back
        val device = Pad.device
        open(MenuPage("Controller, keys and hotkeys", rows, row, back, listOfNotNull(
            if (device == null) "No controller is connected." else "Connected: ${Pads.name(device.id)}. It plays with " +
                (if (ControlSetups.hasPad(device.id)) "its own buttons." else "the buttons for any controller."),
            if (console != null && !own) "${console.label} games play with the buttons for every console."
            else if (console == null) "Consoles with their own buttons don't follow these." else null).joinToString("\n")))
    }

    private fun askDrop(console: Console): Unit = open(MenuPage("${console.label} buttons", listOf(
        "Go back to the ones for every console" to { ControlSetups.dropOwn(console, pad); changed(); show(2) }, "Keep them" to { show(2) }), 1, { show(2) },
        "The buttons and hotkeys set for ${console.label} alone are forgotten."))

    private fun pickConsole() {
        val choices = listOf<Console?>(null) + listOfNotNull(playing) + (Console.entries - setOfNotNull(playing))
        open(MenuPage("Which consoles?", choices.map { choice ->
            (if (choice == console) "▶ " else "") + (if (choice == null) "Every console" else
                "${choice.label}: ${if (ControlSetups.hasOwn(choice, pad)) "its own" else "as every console"}") to { console = choice; show(1) }
        }, choices.indexOf(console), { show(1) }))
    }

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
                (if (id in here) "● " else "○ ") + Pads.name(id) + if (ControlSetups.hasPad(id)) ": its own" else "") to { choose(id) }
        }
        val remove = pad?.let { id -> "Forget the buttons of ${Pads.name(id)}" to { askForget(id) } }
        open(MenuPage("Which controller?", rows + listOfNotNull(remove), ids.indexOf(pad), { show() },
            "● is connected. Pick a controller to give it buttons of its own. They come back by themselves whenever it is connected. Any other one plays with the buttons for any controller."))
    }

    private fun askForget(id: String): Unit = open(MenuPage(Pads.name(id), listOf(
        "Forget its buttons" to {
            ControlSetups.dropPad(id)
            if (Pad.connected.none { it.id == id }) Pads.forget(id)
            pad = null
            changed()
            show()
        }, "Keep them" to ::pickPad), 1, ::pickPad, "It then plays with the buttons for any controller."))

    private fun heading(what: String) = "$what for ${consoleName()}, ${padName()}"
    private fun lines(vararg text: String?) = listOfNotNull(*text).joinToString("\n")
    private fun keysNote() = "${if (pad == null) "Enter or " else ""}${Pad.short(Pad.A)} changes one, ${if (pad == null) "Delete or " else ""}${Pad.short(Pad.X)} clears it."

    /** The row of the page for the buttons (0) or the hotkeys (1). */
    private fun at(page: Int) = (if (console == null) 2 else 3) + page

    /** Which button does what in the game. [note] is what the last change did. */
    private fun buttons(row: Int = 0, note: String? = null) {
        val controls = Controls(console, pad)
        val inputs = controls.gameInputs
        open(MenuPage(heading("Buttons"),
            inputs.mapIndexed { i, input -> "${input.label}: ${controls.describe(input)}" to { ask(controls, input) { buttons(i, it) } } } +
                listOf("Reset to default" to { controls.resetButtons(); changed(); buttons(inputs.size, "Back to the defaults.") }, "Done" to { show(at(0)) }), row, { show(at(0)) },
            lines(note, keysNote(), if (console == null) "Buttons only some consoles have, like the PS1's L2 or the N64's C buttons, are under that console." else null),
            clear = { at -> inputs.getOrNull(at)?.let { controls.clear(it); changed(); buttons(at) } }))
    }

    /** The hotkey button, and what is done with it or with a button alone, as the phone app's Hotkeys page has them. */
    private fun hotkeys(row: Int = 0, note: String? = null) {
        val controls = Controls(console, pad)
        val hotkey = controls.hotkey
        val rows = ArrayList<Pair<String, () -> Unit>>()
        val clears = HashMap<Int, () -> Unit>()
        rows += "Hotkey button: ${hotkey?.let(controls::name) ?: "None"}" to { askHotkey(controls) }
        clears[0] = { controls.setHotkey(null) }
        if (hotkey != null) rows += "Clear hotkey button" to { controls.setHotkey(null); changed(); hotkeys() }
        for (input in controls.hotkeyInputs) {
            val at = rows.size
            clears[at] = { controls.clear(input) }
            rows += "${input.label}: ${controls.describe(input)}" to { ask(controls, input) { hotkeys(at, it) } }
            if (input == Input.FAST_FORWARD) rows += "Fast-forward: ${if (controls.fastForwardToggles) "Toggle" else "Hold"}" to { controls.toggleFastForward(); changed(); hotkeys(at + 1) }
        }
        val reset = rows.size
        rows += "Reset to default" to { controls.resetHotkeys(); changed(); hotkeys(reset.coerceAtMost(controls.hotkeyInputs.size + 2), "Back to the defaults.") }
        rows += "Done" to { show(at(1)) }
        open(MenuPage(heading("Hotkeys"), rows, row, { show(at(1)) }, lines(note,
            hotkey?.takeIf { button -> controls.forPad(button).any { it in controls.gameInputs } }?.let { "${controls.name(it)} reaches the game only when released." },
            "On a controller, quick save, quick load, next and previous slot and exit only work while the hotkey button is held, so they can use a button the game already uses.",
            keysNote()),
            clear = { at -> clears[at]?.let { it(); changed(); hotkeys(at) } }))
    }

    private fun askHotkey(controls: Controls) = press("Hotkey button", "Press a button on the controller. Wait a moment to leave it as it is.", { hotkeys(0, it) }) { _, button ->
        if (button == null) return@press false
        val dropped = controls.on(button)
        fun use() { controls.setHotkey(button); changed(); hotkeys() }
        if (dropped.isEmpty() || button == controls.hotkey) use()
        else open(MenuPage("Hotkey button", listOf("Use it" to ::use, "Cancel" to { hotkeys() }), 0, { hotkeys() },
            "${controls.name(button)} is set for ${dropped.joinToString(", ") { it.label }}. Make it the hotkey button and clear that?"))
        true
    }

    private fun ask(controls: Controls, input: Input, held: Boolean = false, done: (String?) -> Unit) {
        val hotkey = controls.hotkey?.takeIf { input in controls.hotkeyInputs }
        val how = when {
            held -> "${controls.name(hotkey!!)} + ... Now press the other button."
            else -> (if (pad == null) "Press a key or a controller button" else "Press a button on the controller") +
                if (hotkey != null) ", or ${controls.name(hotkey)} and then another button." else "."
        }
        press(input.label, how + " Wait a moment to leave it as it is.", done) { key, button ->
            if (button != null && button == hotkey && !held) { ask(controls, input, true, done); return@press true }
            if (button == null && (key == null || pad != null)) return@press false
            val note = if (button != null) controls.setPad(input, button, held) else controls.setKey(input, key!!)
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
}
