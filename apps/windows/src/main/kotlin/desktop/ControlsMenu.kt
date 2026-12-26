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
        if (console != null) rows += "${console.label} has its own buttons: ${if (own) "yes" else "no"}" to {
            if (own) askDrop(console) else { ControlSetups.startOwn(console, pad); changed(); show(2) }
        }
        if (console == null || own) rows += "Change the buttons" to { list() }
        rows += "Back" to back
        val device = Pad.device
        open(MenuPage("Keys and buttons", rows, row, back, listOfNotNull(
            if (device == null) "No controller is connected." else "Connected: ${Pads.name(device.id)}. It plays with " +
                (if (ControlSetups.hasPad(device.id)) "its own buttons." else "the buttons for any controller."),
            if (console != null && !own) "${console.label} games play with the buttons for every console."
            else if (console == null) "Consoles with their own buttons don't follow these." else null).joinToString("\n")))
    }

    private fun askDrop(console: Console): Unit = open(MenuPage("${console.label} buttons", listOf(
        "Go back to the ones for every console" to { ControlSetups.dropOwn(console, pad); changed(); show(2) }, "Keep them" to { show(2) }), 1, { show(2) },
        "The buttons set for ${console.label} alone are forgotten."))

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

    private fun list(row: Int = 0) {
        val controls = Controls(console, pad)
        val a = Pad.short(Pad.A)
        val x = Pad.short(Pad.X)
        fun clear(at: Int) { controls.inputs.getOrNull(at)?.let { controls.clear(it); changed(); list(at) } }
        open(MenuPage("Buttons for ${consoleName()}, ${padName()}",
            controls.inputs.mapIndexed { i, input -> "${input.label}: ${controls.describe(input)}" to { ask(controls, input, i) } } +
                listOf("Back to how it was" to { controls.reset(); changed(); list() }, "Done" to { show() }), row, { show() },
            "Enter or $a changes one, Delete or $x leaves it without a button." +
                if (console == null) " Buttons only some consoles have, like the PS1's L2 or the N64's C buttons, are under that console." else "", clear = ::clear))
    }

    private fun ask(controls: Controls, input: Input, row: Int) {
        // Every button is an answer here, so without a mouse the way out is to wait.
        val timer = Timer(6_000) { capture(null); list(row) }.apply { isRepeats = false }
        fun leave() { timer.stop(); list(row) }
        open(MenuPage(input.label, listOf("Leave it as it is" to ::leave), 0, ::leave,
            if (pad == null) "Press a key or a controller button. Wait a moment to leave it as it is." else "Press a button on the controller. Wait a moment to leave it as it is."))
        // The press that picked it is not the answer.
        capture { key, button ->
            if (button != null) controls.setPad(input, button) else if (key != null && pad == null) controls.setKey(input, key)
            changed()
            leave()
        }
        timer.start()
    }
}
