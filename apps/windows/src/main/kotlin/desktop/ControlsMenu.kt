package desktop

import com.khumam.gbaduo.emu.Console

/** The pages where a console's keys and controller buttons are picked, in a game and in the library's settings. */
class ControlsMenu(
    private val console: Console,
    private val controls: Controls,
    private val open: (MenuPage) -> Unit,
    private val back: () -> Unit,
    /** Hands the next key or button pressed to the action; [open] forgets it. */
    private val capture: ((key: Int?, button: Int?) -> Unit) -> Unit,
) {
    fun show(row: Int = 0) {
        val rows = controls.inputs.mapIndexed { i, input -> "${input.label}: ${controls.describe(input)}" to { ask(input, i) } }
        open(MenuPage("Keys and buttons", rows + ("Back to how it was" to { controls.reset(); show() }), row, back,
            "Pick one, then press the key or controller button for it. Kept for ${console.label} games."))
    }

    private fun ask(input: Input, row: Int) {
        open(MenuPage(input.label, listOf("Leave it without one" to { controls.clear(input); show(row) }, "Cancel" to { show(row) }),
            back = { show(row) }, text = "Press a key or a controller button."))
        // The press that picked it is not the answer.
        capture { key, button ->
            if (key != null) controls.setKey(input, key)
            if (button != null) controls.setPad(input, button)
            show(row)
        }
    }
}
