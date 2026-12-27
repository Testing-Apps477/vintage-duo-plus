package desktop

/**
 * What a controller's buttons do while a game is played, as in the phone app (its InputMapper). With the hotkey button held,
 * the others do what is set for them with it and nothing new reaches the game. When it is a button of the game too, the game
 * gets it as a tap when it is let go of without another one pressed.
 */
class PadPresses(private val tap: (button: Int) -> Unit) {
    private var held = 0
    private var hotkey = false
    private var alone = false
    /** Pressed with the hotkey button: not the game's until they are let go. */
    private var taken = 0

    /** [now]: every button held. Returns what was just pressed. */
    fun follow(controls: Controls, now: Int): List<Input> {
        val button = controls.hotkey ?: 0
        val new = now and held.inv()
        val gone = held and now.inv()
        val others = new and button.inv()
        held = now
        taken = taken and now
        if (new and button != 0) { hotkey = true; alone = true }
        if (hotkey && others != 0) { alone = false; taken = taken or others }
        if (gone and button != 0) { if (hotkey && alone) tap(button); hotkey = false }
        return if (others and taken != 0) controls.withHotkey(others) else if (others != 0) controls.forPad(others) else emptyList()
    }

    /** What is held now. */
    fun held(controls: Controls): List<Input> =
        controls.forPad(held and taken.inv() and (controls.hotkey ?: 0).inv()) + controls.withHotkey(taken)

    fun forget() { held = 0; taken = 0; hotkey = false }
}
