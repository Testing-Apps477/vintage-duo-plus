package desktop

import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.GbaKeys
import java.awt.event.KeyEvent
import org.json.JSONObject

/** Something a key or a controller button does: a button of the console, a push of its stick, or one of the player's own. */
class Input(val id: String, val label: String, val bit: Int = 0, val stick: Int = -1, val x: Float = 0f, val y: Float = 0f) {
    companion object {
        val MENU = Input("menu", "Open quick menu")
        val CHEATS = Input("cheats", "Open cheats")
        val ACHIEVEMENTS = Input("achievements", "Open achievements")
        val FAST_FORWARD = Input("fast_forward", "Fast-forward")
        val REWIND = Input("rewind", "Rewind")
        val COMPANION = Input("companion", "Companion or guide on or off")
        val COMPANION_BESIDE = Input("companion_beside", "Companion side by side; guide: next marker")
        val COMPANION_BELOW = Input("companion_below", "Companion top and bottom; guide: next page")
        val SAVE = Input("save", "Quick save state")
        val LOAD = Input("load", "Quick load state")
        val NEXT_SLOT = Input("next_slot", "Next save slot")
        val PREVIOUS_SLOT = Input("previous_slot", "Previous save slot")
        val SIXTY_FPS = Input("sixty_fps", "Toggle 60 fps (N64)")
        val EXIT = Input("exit", "Exit game")
    }
}

/**
 * The saved setups, as in the phone app (its ControlPrefs): one for every console, and a console's own where the player gave
 * it one. A controller can have the same of its own; without, it plays with the ones for any controller.
 */
object ControlSetups {
    private val prefs = AppFiles.context.getSharedPreferences("controls", android.content.Context.MODE_PRIVATE)

    private fun key(console: Console?, pad: String?) = (if (pad == null) "" else "pad_${pad}_") + (console?.id ?: "all")

    internal fun read(console: Console?, pad: String?): JSONObject? =
        prefs.getString(key(console, pad), null)?.let { runCatching { JSONObject(it) }.getOrNull() }
    internal fun write(console: Console?, pad: String?, setup: JSONObject) = prefs.edit().putString(key(console, pad), setup.toString()).apply()

    /** True when [console] doesn't follow the setup for every console. */
    fun hasOwn(console: Console, pad: String?) = prefs.contains(key(console, pad))
    /** Starts as the console plays now. */
    fun startOwn(console: Console, pad: String?) = Controls(console, pad).save()
    fun dropOwn(console: Console, pad: String?) = prefs.edit().remove(key(console, pad)).apply()

    fun hasPad(pad: String) = prefs.contains(key(null, pad))
    /** A copy of any controller's, with the consoles' own. */
    fun startPad(pad: String) {
        Controls(null, null).save(pad)
        for (console in Console.entries) if (hasOwn(console, null)) Controls(console, null).save(pad)
    }
    fun dropPad(pad: String) {
        val edit = prefs.edit()
        (Console.entries + null).forEach { edit.remove(key(it, pad)) }
        edit.apply()
    }
}

/**
 * What each input is on, for the keyboard (AWT key codes) and a controller ([Pad]'s bits): in [console]'s games, or null for
 * the setup every console follows. [pad] is the controller's id, null for any.
 *
 * As in the phone app (its ControlScheme), a controller's button has one job alone, and may have another while the [hotkey]
 * button is held. What the game has can be on several buttons and keys at once.
 */
class Controls(private val console: Console?, private val pad: String? = null, private val kind: Pad.Kind = pad?.let(Pads::kind) ?: Pad.Kind.XBOX) {
    /** The console's own. */
    val gameInputs: List<Input> = buttons() + sticks()
    /** What the player does, not the console. */
    val hotkeyInputs: List<Input> = PLAYER.filter { it != Input.SIXTY_FPS || console == null || console == Console.N64 }
    val inputs: List<Input> = gameInputs + hotkeyInputs

    /** The controller's hotkey button. */
    var hotkey: Int? = null
        private set
    /** Fast-forward goes on and off with a press, instead of for as long as it is held. */
    var fastForwardToggles = false
        private set
    /** The hotkey inputs whose button only counts with the hotkey button. */
    private val combined = HashSet<String>()

    private val keys = HashMap<String, Int>()
    private val buttons = HashMap<String, Int>()
    /** The others that do the same as an input's first key or button. Only the console's own inputs have any. */
    private val moreKeys = HashMap<String, List<Int>>()
    private val moreButtons = HashMap<String, List<Int>>()

    init { load() }

    fun forKey(code: Int): Input? = inputs.firstOrNull { keys[it.id] == code || code in moreKeys[it.id].orEmpty() }

    /** Everything the controller's [pressed] buttons mean at once. Its Home button is the menu, unless it is something else. */
    fun forPad(pressed: Int): List<Input> = inputs.filter { it.id !in combined && on(it, pressed) }
        .ifEmpty { if (pressed and Pad.HOME != 0 && hotkey != Pad.HOME) listOf(Input.MENU) else emptyList() }
    /** The same with the hotkey button held. */
    fun withHotkey(pressed: Int): List<Input> = inputs.filter { it.id in combined && on(it, pressed) }
    private fun on(input: Input, pressed: Int) = pressed and all(input, buttons, moreButtons).fold(0, Int::or) != 0
    private fun all(input: Input, map: Map<String, Int>, more: Map<String, List<Int>>) = listOfNotNull(map[input.id]) + more[input.id].orEmpty()

    /** What an input is on, for the player: "A button", "Back + RB", "LT or RT", or null. */
    fun onPad(input: Input): String? = buttons[input.id]?.let {
        if (input.id in combined) "${name(hotkey!!)} + ${name(it)}"
        else if (moreButtons[input.id] != null) all(input, buttons, moreButtons).joinToString(" or ", transform = ::name)
        else Pad.name(it, kind)
    }
    /** The keyboard is the same for every controller. */
    fun onKeyboard(input: Input): String? = all(input, keys, moreKeys).ifEmpty { null }?.joinToString(" or ", transform = KeyEvent::getKeyText)
    /** Whether it is on more than one button or key. */
    fun hasSeveral(input: Input) = input.id in moreButtons || pad == null && input.id in moreKeys
    fun name(button: Int) = Pad.name(button, kind).removeSuffix(" button")

    /** A key has one job: the input that had it gets the old one of this. This and the next ones return what else changed, to tell the player. */
    fun setKey(input: Input, code: Int): String? {
        val before = keys[input.id]
        moreKeys -= input.id
        val freed = free(code, moreKeys) ?: if (before == null) promote(code, keys, moreKeys) else null
        val owner = inputs.firstOrNull { it != input && keys[it.id] == code }
        if (owner != null) { if (before != null) keys[owner.id] = before else keys -= owner.id }
        keys[input.id] = code
        save()
        return freed?.let { lost(KeyEvent.getKeyText(code), it) } ?: owner?.let { moved(before?.let(KeyEvent::getKeyText), it) }
    }

    /** [held]: with the hotkey button. The inputs in [HOTKEY_ONLY] always are, so they never take a button from the game. */
    fun setPad(input: Input, button: Int, held: Boolean = false): String? {
        val isHotkey = input in hotkeyInputs
        val combine = held || input in HOTKEY_ONLY
        if (isHotkey && button == hotkey) return "That's the hotkey button."
        if (combine && hotkey == null) return "Set a hotkey button first: on a controller this only works while it is held."
        val before = buttons[input.id].takeIf { (input.id in combined) == combine }
        val first = owner(button, buttons)
        if (!combine && before == null && isHotkey && first in gameInputs && first!!.id !in moreButtons) return "${name(button)} is used by ${first.label}, which needs a button. Pick another."
        moreButtons -= input.id
        val freed = if (combine) null else free(button, moreButtons) ?: if (before == null) promote(button, buttons, moreButtons) else null
        val owner = inputs.firstOrNull { it != input && buttons[it.id] == button && (it.id in combined) == combine }
        if (owner != null) {
            if (before != null) buttons[owner.id] = before else unset(owner)
        }
        buttons[input.id] = button
        if (combine) combined += input.id else combined -= input.id
        save()
        return freed?.let { lost(name(button), it) } ?: owner?.let { moved(before?.let(::name), it) }
    }

    /** One more key for one of the console's inputs, which keeps the ones it has. */
    fun addKey(input: Input, code: Int): String? = if (keys[input.id] == null) setKey(input, code) else add(input, code, keys, moreKeys, "key", KeyEvent::getKeyText)
    /** The same with a controller's button. */
    fun addPad(input: Input, button: Int): String? = if (buttons[input.id] == null) setPad(input, button) else add(input, button, buttons, moreButtons, "button", ::name)

    private fun add(input: Input, code: Int, map: HashMap<String, Int>, more: HashMap<String, List<Int>>, what: String, name: (Int) -> String): String? {
        if (code in all(input, map, more)) return "${name(code)} is already on ${input.label}."
        val freed = free(code, more) ?: promote(code, map, more)
        val owner = if (freed != null) null else owner(code, map)
        // There is nothing to give in return, so only a hotkey can lose its button, but not the way to the menu.
        if (owner != null && (owner in gameInputs || owner == Input.MENU)) return "${name(code)} is used by ${owner.label}, which needs a $what. Pick another."
        if (owner != null) map -= owner.id
        more[input.id] = more[input.id].orEmpty() + code
        save()
        return freed?.let { lost(name(code), it) } ?: owner?.let { moved(null, it) }
    }

    /** What [code] does alone, as its first key or button. */
    private fun owner(code: Int, map: Map<String, Int>) = inputs.firstOrNull { map[it.id] == code && (map === keys || it.id !in combined) }
    /** Takes [code] from the input that has it besides its first one. */
    private fun free(code: Int, more: HashMap<String, List<Int>>): Input? = gameInputs.firstOrNull { code in more[it.id].orEmpty() }?.also { drop(it, code, more) }
    /** Takes [code] from the input that has it first, if another of its own can be the first. */
    private fun promote(code: Int, map: HashMap<String, Int>, more: HashMap<String, List<Int>>): Input? {
        val owner = owner(code, map) ?: return null
        val next = more[owner.id]?.first() ?: return null
        map[owner.id] = next
        drop(owner, next, more)
        return owner
    }
    private fun drop(input: Input, code: Int, more: HashMap<String, List<Int>>) {
        val left = more[input.id].orEmpty() - code
        if (left.isEmpty()) more -= input.id else more[input.id] = left
    }

    private fun lost(code: String, owner: Input) = "$code is no longer on ${owner.label}."
    private fun moved(to: String?, owner: Input) = if (to == null) "${owner.label} was cleared." else "$to moved to ${owner.label}."

    /** The hotkey inputs that are on [button], which lose it when it becomes the hotkey button. */
    fun on(button: Int): List<Input> = hotkeyInputs.filter { buttons[it.id] == button }
    /** Without one nothing can be held, so what needed it is cleared. */
    fun setHotkey(button: Int?) {
        (if (button == null) hotkeyInputs.filter { it.id in combined } else on(button)).forEach(::unset)
        hotkey = button
        save()
    }
    fun toggleFastForward() { fastForwardToggles = !fastForwardToggles; save() }

    private fun unset(input: Input) { buttons -= input.id; moreButtons -= input.id; combined -= input.id }
    fun clear(input: Input) { if (pad == null) { keys -= input.id; moreKeys -= input.id }; unset(input); save() }

    /** The buttons as they were: a hotkey on one of them is cleared. */
    fun resetButtons() {
        fun reset(map: HashMap<String, Int>, defaults: Map<String, Int>, alone: (String) -> Boolean) {
            val usual = defaults.filterKeys { id -> gameInputs.any { it.id == id } }
            gameInputs.forEach { map -= it.id }
            map.entries.removeIf { alone(it.key) && it.value in usual.values }
            map += usual
        }
        moreKeys.clear()
        moreButtons.clear()
        reset(keys, defaultKeys(console)) { true }
        reset(buttons, printed(defaultPad(console))) { it !in combined }
        save()
    }

    /** The hotkeys as they were, but for what the game's buttons are on now. */
    fun resetHotkeys() {
        fun reset(map: HashMap<String, Int>, more: Map<String, List<Int>>, defaults: Map<String, Int>) {
            hotkeyInputs.forEach { map -= it.id }
            for (input in hotkeyInputs) defaults[input.id]?.let { if (it !in map.values && it !in more.values.flatten()) map[input.id] = it }
        }
        reset(keys, moreKeys, defaultKeys(console))
        reset(buttons, moreButtons, defaultPad(console))
        hotkey = null
        combined.clear()
        fastForwardToggles = false
        save()
    }

    private fun load() {
        val owner = pad?.takeIf(ControlSetups::hasPad)
        (console?.let { ControlSetups.read(it, owner) } ?: ControlSetups.read(null, owner))?.let { setup ->
            hotkey = setup.optInt("hotkey").takeIf { it != 0 }
            fastForwardToggles = setup.optBoolean("ff_toggles")
            if (hotkey != null) setup.optJSONArray("combined")?.map { it.toString() }?.let { saved -> combined += hotkeyInputs.map { it.id }.filter { it in saved } }
        }
        keys.putAll(find("keys", null, ::defaultKeys))
        val found = find("pad", owner, ::defaultPad)
        buttons.putAll(if (console != null && pad != null && owner != null && ControlSetups.hasOwn(console, owner)) found else printed(found))
        inputs.map { it.id }.toSet().let { keys.keys.retainAll(it); buttons.keys.retainAll(it) }
        findMore("more_keys", null, keys, moreKeys)
        findMore("more_pad", owner, buttons, moreButtons)
    }

    /** The other keys or buttons, from where [find] has the first ones; without those that do something else on this console. */
    private fun findMore(name: String, owner: String?, map: HashMap<String, Int>, more: HashMap<String, List<Int>>) {
        val saved = (console?.let { ControlSetups.read(it, owner) } ?: ControlSetups.read(null, owner))?.let { readMore(it, name) } ?: return
        val taken = (if (map === keys) map else map.filterKeys { it !in combined }).values.toHashSet()
        for (input in gameInputs) {
            val codes = saved[input.id].orEmpty().filter(taken::add)
            if (codes.isEmpty()) continue
            val rest = if (input.id in map) codes else { map[input.id] = codes.first(); codes.drop(1) }
            if (rest.isNotEmpty()) more[input.id] = rest
        }
    }
    private fun readMore(setup: JSONObject, name: String): Map<String, List<Int>> {
        val saved = setup.optJSONObject(name) ?: return emptyMap()
        return saved.keySet().associateWith { id -> saved.optJSONArray(id)?.mapNotNull { (it as? Number)?.toInt() }.orEmpty() }
    }

    /** The console's own [map], or the one for every console as this console plays it. */
    private fun find(map: String, owner: String?, defaults: (Console?) -> Map<String, Int>): Map<String, Int> {
        // Only of the buttons this console has.
        val own = defaults(console).filterKeys { id -> inputs.any { it.id == id } }
        console?.let { ControlSetups.read(it, owner) }?.let { return read(it, map, inputs, own) }
        val usual = defaults(null)
        val all = ControlSetups.read(null, owner)?.let { read(it, map, buttons(null) + PLAYER, usual) } ?: usual
        if (console == null) return all
        if (map == "keys") return spread(all, usual, own)
        // The ones with the hotkey button are in nobody's way.
        val out = HashMap(spread(all - combined, usual, own) - combined + all.filterKeys { it in combined })
        // On some consoles something starts on the button that is the hotkey button: it goes to a stick's click, if one is free.
        for (input in hotkeyInputs) if (hotkey != null && input.id !in combined && out[input.id] == hotkey) {
            out -= input.id
            val taken = out.filterKeys { it !in combined }.values + hotkey
            val free = listOf(Pad.LEFT_STICK, Pad.RIGHT_STICK).firstOrNull { it !in taken }
            if (free != null) out[input.id] = free
            // There is always a way to the menu.
            else if (input == Input.MENU) (listOf(Pad.START, Pad.BACK, Pad.A, Pad.B, Pad.X, Pad.Y) - out.filterKeys { it in combined }.values - hotkey!!).firstOrNull()
                ?.let { out[input.id] = it; combined += input.id }
        }
        return out
    }

    private fun read(setup: JSONObject, name: String, inputs: List<Input>, defaults: Map<String, Int>): Map<String, Int> {
        val saved = setup.optJSONObject(name) ?: return defaults
        val out = HashMap<String, Int>()
        for (input in inputs) if (saved.has(input.id)) out[input.id] = saved.getInt(input.id)
        // One that is new since this was saved starts on its usual key, if that is free.
        val known = setup.optJSONArray("known")?.map { it.toString() } ?: FIRST
        val more = readMore(setup, "more_$name").values.flatten()
        for (input in inputs) if (input.id !in known) defaults[input.id]?.let { if (it !in out.values && it !in more) out[input.id] = it }
        return out
    }

    /**
     * What the player changed for every console ([all], where it isn't [usual]) put onto this console's [defaults]. The
     * buttons only this console has (the PS1's L2 and R2, the N64's Z) keep theirs from a hotkey, and whatever loses its
     * button gets one that is free, so nothing the console starts with is left without.
     */
    private fun spread(all: Map<String, Int>, usual: Map<String, Int>, defaults: Map<String, Int>): Map<String, Int> {
        val everywhere = buttons(null).map { it.id }.toSet()
        val hotkeys = PLAYER.map { it.id }.toSet()
        val changed = inputs.map { it.id }.filter { (it in everywhere || it in hotkeys) && all[it] != usual[it] }
        val out = HashMap(defaults - changed.toSet())
        val homeless = ArrayList<String>()
        fun place(id: String) {
            val code = all[id] ?: return
            val owner = out.entries.firstOrNull { it.value == code }?.key
            if (owner != null && id in hotkeys && owner !in hotkeys) { homeless += id; return }
            if (owner != null) { out -= owner; homeless += owner }
            out[id] = code
        }
        changed.filter { it in everywhere }.forEach(::place)
        // Rewind on the PS1, for one, starts without a button: it only gets one that nothing else needs.
        val (needed, extra) = changed.filter { it in hotkeys }.partition { it in defaults }
        needed.forEach(::place)
        for (id in inputs.map { it.id }.filter { it in homeless }) {
            val free = listOfNotNull(defaults[id]) + inputs.mapNotNull { defaults[it.id] }.asReversed() - setOfNotNull(hotkey)
            free.firstOrNull { it !in out.values }?.let { out[id] = it }
        }
        for (id in extra) all[id]?.let { if (it !in out.values) out[id] = it }
        return out
    }

    /** On a PlayStation controller, PlayStation games' Cross and the others are where they are printed, until they are changed. */
    private fun printed(found: Map<String, Int>): Map<String, Int> {
        val usual = mapOf("a" to Pad.A, "b" to Pad.B, "x" to Pad.X, "y" to Pad.Y)
        if (kind != Pad.Kind.PLAYSTATION || console != Console.PSX && console != Console.PSP || usual.any { (id, button) -> found[id] != button }) return found
        return found + mapOf("a" to Pad.B, "b" to Pad.A, "x" to Pad.Y, "y" to Pad.X)
    }

    internal fun save(to: String? = pad) {
        val setup = JSONObject().put("pad", JSONObject(buttons)).put("more_pad", JSONObject(moreButtons)).put("known", org.json.JSONArray(inputs.map { it.id }))
            .put("hotkey", hotkey ?: 0).put("combined", org.json.JSONArray(combined)).put("ff_toggles", fastForwardToggles)
        ControlSetups.write(console, to, if (to == null) setup.put("keys", JSONObject(keys)).put("more_keys", JSONObject(moreKeys)) else setup)
    }

    private fun buttons(console: Console? = this.console): List<Input> {
        val names = when (console) {
            Console.N64 -> mapOf(GbaKeys.L2 to "Z", GbaKeys.X to "C-up", GbaKeys.Y to "C-left", GbaKeys.L3 to "C-down", GbaKeys.R3 to "C-right")
            Console.PSX, Console.PSP -> mapOf(GbaKeys.A to "Circle", GbaKeys.B to "Cross", GbaKeys.X to "Triangle", GbaKeys.Y to "Square",
                GbaKeys.L to "L1".takeIf { console == Console.PSX }.orEmpty().ifEmpty { "L" }, GbaKeys.R to if (console == Console.PSX) "R1" else "R")
            Console.NES -> mapOf(GbaKeys.X to "Turbo A", GbaKeys.Y to "Turbo B")
            else -> emptyMap()
        }
        return BUTTONS.filter { if (console == null) it.id !in NOT_EVERYWHERE else it.bit and console.keyMask != 0 }.map { Input(it.id, names[it.bit] ?: it.label, it.bit) }
    }

    private fun sticks(): List<Input> {
        fun stick(index: Int, id: String, label: String) = listOf(
            Input("${id}_up", "$label up", stick = index, y = -1f), Input("${id}_down", "$label down", stick = index, y = 1f),
            Input("${id}_left", "$label left", stick = index, x = -1f), Input("${id}_right", "$label right", stick = index, x = 1f))
        return if (console?.hasStick == true) stick(0, "stick", "Stick") else emptyList()
    }

    private fun defaultKeys(console: Console?): Map<String, Int> {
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
            "previous_slot" to KeyEvent.VK_F3, "next_slot" to KeyEvent.VK_F4,
        ) + (if (console == Console.N64) mapOf("l2" to KeyEvent.VK_A)
            else mapOf("x" to KeyEvent.VK_S, "y" to KeyEvent.VK_A, "l2" to KeyEvent.VK_1, "r2" to KeyEvent.VK_2, "l3" to KeyEvent.VK_3, "r3" to KeyEvent.VK_4))
    }

    /** The phone app's layout: menu on L2 and fast-forward on R2, or on the stick clicks where the console has buttons there itself. */
    private fun defaultPad(console: Console?): Map<String, Int> = mapOf(
        "up" to Pad.UP, "down" to Pad.DOWN, "left" to Pad.LEFT, "right" to Pad.RIGHT, "a" to Pad.A, "b" to Pad.B, "x" to Pad.X, "y" to Pad.Y,
        "l" to Pad.LEFT_BUTTON, "r" to Pad.RIGHT_BUTTON, "start" to Pad.START, "select" to Pad.BACK,
    ) + when (console) {
        Console.PSX -> mapOf("l2" to Pad.LEFT_TRIGGER, "r2" to Pad.RIGHT_TRIGGER, "menu" to Pad.LEFT_STICK, "fast_forward" to Pad.RIGHT_STICK)
        Console.N64 -> mapOf("l2" to Pad.LEFT_TRIGGER, "fast_forward" to Pad.RIGHT_TRIGGER, "menu" to Pad.LEFT_STICK,
            "companion" to Pad.RIGHT_STICK, "companion_below" to Pad.BACK)
        else -> mapOf("menu" to Pad.LEFT_TRIGGER, "fast_forward" to Pad.RIGHT_TRIGGER, "rewind" to Pad.LEFT_STICK, "companion" to Pad.RIGHT_STICK)
    }

    companion object {
        /** On a controller only with the hotkey button, so none happens by accident. */
        val HOTKEY_ONLY = setOf(Input.SAVE, Input.LOAD, Input.NEXT_SLOT, Input.PREVIOUS_SLOT, Input.EXIT)

        /** In the order the Hotkeys page has them. */
        private val PLAYER = listOf(Input.MENU, Input.CHEATS, Input.ACHIEVEMENTS, Input.COMPANION, Input.COMPANION_BESIDE, Input.COMPANION_BELOW, Input.FAST_FORWARD, Input.REWIND,
            Input.SAVE, Input.LOAD, Input.NEXT_SLOT, Input.PREVIOUS_SLOT, Input.SIXTY_FPS, Input.EXIT)
        /** Buttons few consoles have: a setup for every console leaves them where they are. */
        private val NOT_EVERYWHERE = setOf("l2", "r2", "l3", "r3")
        /** The inputs there were before setups said which ones they know. */
        private val FIRST = listOf("a", "b", "x", "y", "l", "r", "l2", "r2", "l3", "r3", "start", "select", "up", "down", "left", "right",
            "stick_up", "stick_down", "stick_left", "stick_right", "menu", "fast_forward", "rewind", "companion", "save", "load")
        private val BUTTONS = listOf(
            Input("a", "A", GbaKeys.A), Input("b", "B", GbaKeys.B), Input("x", "X", GbaKeys.X), Input("y", "Y", GbaKeys.Y),
            Input("l", "L", GbaKeys.L), Input("r", "R", GbaKeys.R), Input("l2", "L2", GbaKeys.L2), Input("r2", "R2", GbaKeys.R2),
            Input("l3", "L3", GbaKeys.L3), Input("r3", "R3", GbaKeys.R3), Input("start", "Start", GbaKeys.START), Input("select", "Select", GbaKeys.SELECT),
            Input("up", "Up", GbaKeys.UP), Input("down", "Down", GbaKeys.DOWN), Input("left", "Left", GbaKeys.LEFT), Input("right", "Right", GbaKeys.RIGHT),
        )
    }
}
