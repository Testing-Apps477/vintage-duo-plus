package desktop

import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.GbaKeys
import java.awt.event.KeyEvent
import org.json.JSONObject

/** Something a key or a controller button does: a button of the console, a push of its stick, or one of the player's own. */
class Input(val id: String, val label: String, val bit: Int = 0, val stick: Int = -1, val x: Float = 0f, val y: Float = 0f) {
    companion object {
        val MENU = Input("menu", "Menu")
        val FAST_FORWARD = Input("fast_forward", "Fast-forward (hold)")
        val REWIND = Input("rewind", "Rewind")
        val COMPANION = Input("companion", "Companion on or off")
        val COMPANION_BESIDE = Input("companion_beside", "Companion side by side")
        val COMPANION_BELOW = Input("companion_below", "Companion top and bottom")
        val SAVE = Input("save", "Quick save")
        val LOAD = Input("load", "Quick load")
    }
}

/** What each input of one console is on, for the keyboard (AWT key codes) and the controller ([Pad]'s bits). Kept per console. */
class Controls(private val console: Console) {
    val inputs: List<Input> = buttons() + sticks() + listOf(Input.MENU, Input.FAST_FORWARD, Input.REWIND, Input.COMPANION,
        Input.COMPANION_BESIDE, Input.COMPANION_BELOW, Input.SAVE, Input.LOAD)

    private val prefs = AppFiles.context.getSharedPreferences("controls", android.content.Context.MODE_PRIVATE)
    private val keys = HashMap<String, Int>()
    private val pad = HashMap<String, Int>()

    init { load() }

    fun forKey(code: Int): Input? = inputs.firstOrNull { keys[it.id] == code }

    /** Everything the controller's [pressed] buttons mean at once. */
    fun forPad(pressed: Int): List<Input> = inputs.filter { input -> pad[input.id]?.let { pressed and it != 0 } == true }

    /** "X · A button". */
    fun describe(input: Input): String =
        listOfNotNull(keys[input.id]?.let(KeyEvent::getKeyText), pad[input.id]?.let(Pad::name)).joinToString(" · ").ifEmpty { "nothing" }

    fun setKey(input: Input, code: Int) = set(keys, input, code)
    fun setPad(input: Input, button: Int) = set(pad, input, button)

    fun clear(input: Input) { keys -= input.id; pad -= input.id; save() }
    fun reset() { prefs.edit().remove(console.id).apply(); load() }

    /** A key has one job: the input that had it gets the old one of this. */
    private fun set(map: HashMap<String, Int>, input: Input, code: Int) {
        val before = map[input.id]
        map.entries.firstOrNull { it.value == code && it.key != input.id }?.key?.let { if (before != null) map[it] = before else map.remove(it) }
        map[input.id] = code
        save()
    }

    private fun load() {
        keys.clear()
        pad.clear()
        val saved = prefs.getString(console.id, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        fun read(name: String, into: HashMap<String, Int>, defaults: Map<String, Int>) {
            val map = saved?.optJSONObject(name)
            if (map == null) into.putAll(defaults) else {
                map.keySet().forEach { into[it] = map.getInt(it) }
                // Saved before an input was there: it gets its usual key, if that is still free.
                val known = saved.optJSONArray("known")?.map { it.toString() }
                val added = if (known == null) listOf(Input.COMPANION_BESIDE, Input.COMPANION_BELOW) else inputs.filter { it.id !in known }
                for (input in added) defaults[input.id]?.let { if (it !in into.values) into[input.id] = it }
            }
            into.keys.retainAll(inputs.map { it.id }.toSet())
        }
        read("keys", keys, defaultKeys())
        read("pad", pad, defaultPad())
    }

    private fun save() = prefs.edit().putString(console.id, JSONObject().put("keys", JSONObject(keys)).put("pad", JSONObject(pad))
        .put("known", org.json.JSONArray(inputs.map { it.id })).toString()).apply()

    private fun buttons(): List<Input> {
        val names = when (console) {
            Console.N64 -> mapOf(GbaKeys.L2 to "Z", GbaKeys.X to "C-up", GbaKeys.Y to "C-left", GbaKeys.L3 to "C-down", GbaKeys.R3 to "C-right")
            Console.PSX, Console.PSP -> mapOf(GbaKeys.A to "Circle", GbaKeys.B to "Cross", GbaKeys.X to "Triangle", GbaKeys.Y to "Square",
                GbaKeys.L to "L1".takeIf { console == Console.PSX }.orEmpty().ifEmpty { "L" }, GbaKeys.R to if (console == Console.PSX) "R1" else "R")
            Console.NES -> mapOf(GbaKeys.X to "Turbo A", GbaKeys.Y to "Turbo B")
            else -> emptyMap()
        }
        return BUTTONS.filter { it.bit and console.keyMask != 0 }.map { Input(it.id, names[it.bit] ?: it.label, it.bit) }
    }

    private fun sticks(): List<Input> {
        fun stick(index: Int, id: String, label: String) = listOf(
            Input("${id}_up", "$label up", stick = index, y = -1f), Input("${id}_down", "$label down", stick = index, y = 1f),
            Input("${id}_left", "$label left", stick = index, x = -1f), Input("${id}_right", "$label right", stick = index, x = 1f))
        return if (console.hasStick) stick(0, "stick", "Stick") else emptyList()
    }

    private fun defaultKeys(): Map<String, Int> {
        val arrows = listOf(KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT)
        val second = listOf(KeyEvent.VK_I, KeyEvent.VK_K, KeyEvent.VK_J, KeyEvent.VK_L)
        val pad = listOf("up", "down", "left", "right")
        val stick = pad.map { "stick_$it" }
        val directions = when (console) {
            // The N64's stick is what its games are played with, and its C buttons are four more.
            Console.N64 -> stick.zip(arrows) + listOf("x", "l3", "y", "r3").zip(second) +
                pad.zip(listOf(KeyEvent.VK_T, KeyEvent.VK_G, KeyEvent.VK_F, KeyEvent.VK_H))
            else -> pad.zip(arrows) + stick.zip(second)
        }
        return directions.toMap() + mapOf(
            "a" to KeyEvent.VK_X, "b" to KeyEvent.VK_Z, "l" to KeyEvent.VK_Q, "r" to KeyEvent.VK_W,
            "start" to KeyEvent.VK_ENTER, "select" to KeyEvent.VK_BACK_SPACE,
            "menu" to KeyEvent.VK_ESCAPE, "fast_forward" to KeyEvent.VK_TAB, "rewind" to KeyEvent.VK_R,
            "companion" to KeyEvent.VK_F10, "companion_beside" to KeyEvent.VK_F7, "companion_below" to KeyEvent.VK_F9, "save" to KeyEvent.VK_F5, "load" to KeyEvent.VK_F8,
        ) + (if (console == Console.N64) mapOf("l2" to KeyEvent.VK_A)
            else mapOf("x" to KeyEvent.VK_S, "y" to KeyEvent.VK_A, "l2" to KeyEvent.VK_1, "r2" to KeyEvent.VK_2, "l3" to KeyEvent.VK_3, "r3" to KeyEvent.VK_4))
    }

    /** The phone app's layout: menu on L2 and fast-forward on R2, or on the stick clicks where the console has buttons there itself. */
    private fun defaultPad(): Map<String, Int> = mapOf(
        "up" to Pad.UP, "down" to Pad.DOWN, "left" to Pad.LEFT, "right" to Pad.RIGHT, "a" to Pad.A, "b" to Pad.B, "x" to Pad.X, "y" to Pad.Y,
        "l" to Pad.LEFT_BUTTON, "r" to Pad.RIGHT_BUTTON, "start" to Pad.START, "select" to Pad.BACK,
    ) + when (console) {
        Console.PSX -> mapOf("l2" to Pad.LEFT_TRIGGER, "r2" to Pad.RIGHT_TRIGGER, "menu" to Pad.LEFT_STICK, "fast_forward" to Pad.RIGHT_STICK)
        Console.N64 -> mapOf("l2" to Pad.LEFT_TRIGGER, "fast_forward" to Pad.RIGHT_TRIGGER, "menu" to Pad.LEFT_STICK,
            "companion" to Pad.RIGHT_STICK, "companion_below" to Pad.BACK)
        else -> mapOf("menu" to Pad.LEFT_TRIGGER, "fast_forward" to Pad.RIGHT_TRIGGER, "rewind" to Pad.LEFT_STICK, "companion" to Pad.RIGHT_STICK)
    }

    private companion object {
        val BUTTONS = listOf(
            Input("a", "A", GbaKeys.A), Input("b", "B", GbaKeys.B), Input("x", "X", GbaKeys.X), Input("y", "Y", GbaKeys.Y),
            Input("l", "L", GbaKeys.L), Input("r", "R", GbaKeys.R), Input("l2", "L2", GbaKeys.L2), Input("r2", "R2", GbaKeys.R2),
            Input("l3", "L3", GbaKeys.L3), Input("r3", "R3", GbaKeys.R3), Input("start", "Start", GbaKeys.START), Input("select", "Select", GbaKeys.SELECT),
            Input("up", "Up", GbaKeys.UP), Input("down", "Down", GbaKeys.DOWN), Input("left", "Left", GbaKeys.LEFT), Input("right", "Right", GbaKeys.RIGHT),
        )
    }
}
