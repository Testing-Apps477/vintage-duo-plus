package com.khumam.gbaduo.controls

import android.view.KeyEvent
import com.khumam.gbaduo.emu.GbaKeys

/** Names a player would recognise for built-in buttons. Pure. */
object KeyNames {

    fun name(keyCode: Int): String = when (keyCode) {
        KeyEvent.KEYCODE_BUTTON_A -> "A"
        KeyEvent.KEYCODE_BUTTON_B -> "B"
        KeyEvent.KEYCODE_BUTTON_X -> "X"
        KeyEvent.KEYCODE_BUTTON_Y -> "Y"
        KeyEvent.KEYCODE_BUTTON_L1 -> "L1"
        KeyEvent.KEYCODE_BUTTON_R1 -> "R1"
        KeyEvent.KEYCODE_BUTTON_L2 -> "L2"
        KeyEvent.KEYCODE_BUTTON_R2 -> "R2"
        KeyEvent.KEYCODE_BUTTON_THUMBL -> "L3"
        KeyEvent.KEYCODE_BUTTON_THUMBR -> "R3"
        KeyEvent.KEYCODE_BUTTON_START -> "Start"
        KeyEvent.KEYCODE_BUTTON_SELECT -> "Select"
        KeyEvent.KEYCODE_DPAD_UP -> "Up"
        KeyEvent.KEYCODE_DPAD_DOWN -> "Down"
        KeyEvent.KEYCODE_DPAD_LEFT -> "Left"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "Right"
        KeyEvent.KEYCODE_BUTTON_MODE -> "Home"
        else -> fallback(keyCode)
    }

    /**
     * What the pad calls its buttons. X and Y are the SNES's; the NES drives FCEUmm's turbo A and B with X and R and
     * with Y and L. With no game running (the settings pages) both uses are named.
     */
    fun gameButton(bit: Int, console: com.khumam.gbaduo.emu.Console? = null): String =
        if (console == com.khumam.gbaduo.emu.Console.PSX) psxButton(bit)
        else if (console == com.khumam.gbaduo.emu.Console.PSP) (if (bit == GbaKeys.L || bit == GbaKeys.R) gameButton(bit) else psxButton(bit))
        else if (console == com.khumam.gbaduo.emu.Console.N64) n64Button(bit) else when (bit) {
        GbaKeys.A -> "A"
        GbaKeys.B -> "B"
        GbaKeys.X -> when (console) { com.khumam.gbaduo.emu.Console.NES -> "Turbo A"; null -> "X (NES turbo A)"; else -> "X" }
        GbaKeys.Y -> when (console) { com.khumam.gbaduo.emu.Console.NES -> "Turbo B"; null -> "Y (NES turbo B)"; else -> "Y" }
        GbaKeys.L -> if (console == com.khumam.gbaduo.emu.Console.NES) "Turbo B (L)" else "L"
        GbaKeys.R -> if (console == com.khumam.gbaduo.emu.Console.NES) "Turbo A (R)" else "R"
        GbaKeys.START -> "Start"
        GbaKeys.SELECT -> "Select"
        GbaKeys.UP -> "Up"
        GbaKeys.DOWN -> "Down"
        GbaKeys.LEFT -> "Left"
        else -> "Right"
    }

    /** What the PlayStation pad calls its buttons: A is Circle, B Cross, X Triangle, Y Square, where the SNES had them. */
    private fun psxButton(bit: Int): String = when (bit) {
        GbaKeys.A -> "Circle"
        GbaKeys.B -> "Cross"
        GbaKeys.X -> "Triangle"
        GbaKeys.Y -> "Square"
        GbaKeys.L -> "L1"
        GbaKeys.R -> "R1"
        GbaKeys.L2 -> "L2"
        GbaKeys.R2 -> "R2"
        GbaKeys.L3 -> "L3"
        GbaKeys.R3 -> "R3"
        else -> gameButton(bit)
    }

    /** The N64 pad's buttons on the app's bits (see Console.N64). */
    private fun n64Button(bit: Int): String = when (bit) {
        GbaKeys.L2 -> "Z"
        GbaKeys.X -> "C-Up"
        GbaKeys.Y -> "C-Left"
        GbaKeys.L3 -> "C-Down"
        GbaKeys.R3 -> "C-Right"
        else -> gameButton(bit)
    }

    private fun fallback(keyCode: Int): String {
        if (keyCode >= PadInput.UNKNOWN_BASE) return "Button ${keyCode - PadInput.UNKNOWN_BASE}"
        val raw = runCatching { KeyEvent.keyCodeToString(keyCode) }.getOrNull() ?: return "Key $keyCode"
        return raw.removePrefix("KEYCODE_").lowercase().split('_')
            .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
    }

    /** "L2", or "L2 or R2" for a game button on several. */
    fun anyOf(keyCodes: List<Int>): String = keyCodes.joinToString(" or ") { name(it) }

    /** "R1", "Select + R1", or [notSet] for no binding. */
    fun describe(binding: Binding?, hotkeyButton: Int?, notSet: String): String = when (binding) {
        null -> notSet
        is Binding.Single -> name(binding.keyCode)
        is Binding.WithHotkey -> (hotkeyButton?.let { name(it) + " + " } ?: "") + name(binding.keyCode)
    }
}
