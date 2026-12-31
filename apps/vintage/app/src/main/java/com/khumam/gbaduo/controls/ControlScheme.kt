package com.khumam.gbaduo.controls

import android.view.KeyEvent
import com.khumam.gbaduo.emu.GbaKeys

/** The things a hotkey can do, in the order the Hotkeys page lists them. */
enum class HotkeyAction {
    QUICK_MENU, CHEATS, ACHIEVEMENTS, COMPANION, FAST_FORWARD, REWIND, QUICK_SAVE, QUICK_LOAD, NEXT_SLOT, PREV_SLOT, SMOOTHING, SIXTY_FPS, EXIT;

    /**
     * True for actions that only ever fire while the hotkey button is held. Their button may
     * be any key (a game button included): pressed alone it does its normal job.
     */
    val hotkeyOnly: Boolean
        get() = this == QUICK_SAVE || this == QUICK_LOAD || this == NEXT_SLOT || this == PREV_SLOT || this == EXIT
}

enum class FastForwardMode { HOLD, TOGGLE }

/** What triggers an action: its key alone, or its key while the hotkey button is held. */
sealed interface Binding {
    val keyCode: Int

    data class Single(override val keyCode: Int) : Binding
    data class WithHotkey(override val keyCode: Int) : Binding
}

/** The `GbaKeys` bits in the order the Button mapping page lists them. */
val GAME_BUTTONS: List<Int> = listOf(
    GbaKeys.A, GbaKeys.B, GbaKeys.X, GbaKeys.Y, GbaKeys.L, GbaKeys.R, GbaKeys.START, GbaKeys.SELECT,
    GbaKeys.UP, GbaKeys.DOWN, GbaKeys.LEFT, GbaKeys.RIGHT,
)

sealed interface Target {
    data class Button(val bit: Int) : Target
    data class Action(val action: HotkeyAction) : Target
}

/**
 * A key that changed owner as a side effect of an assignment. [keyCode] 0 means the owner was cleared instead; [taken]
 * that [keyCode] was one of several the owner has, and it keeps the others.
 */
data class Moved(val keyCode: Int, val to: Target, val taken: Boolean = false)

enum class Refusal { BACK_KEY, IS_HOTKEY_BUTTON, WOULD_LEAVE_BUTTON_EMPTY, NEEDS_HOTKEY_BUTTON }

sealed interface Change {
    data class Done(val scheme: ControlScheme, val moved: Moved?) : Change
    data class Refused(val reason: Refusal) : Change
}

/**
 * Which built-in button does what. Immutable and pure: every edit returns a new scheme.
 *
 * One button has at most one job: a game button, or a [Binding.Single] action. Giving a
 * used button to something else swaps the two. [Binding.WithHotkey] bindings only count
 * while the hotkey button is held, so they may reuse any key except the hotkey button.
 * Back is not part of the scheme: it always opens the quick menu.
 *
 * A game button can be on several keys at once, and any of them presses it.
 *
 * @param buttons `GbaKeys` bit → key code.
 * @param more the keys a game button has besides its one in [buttons]. No key is in both, or in here twice.
 * @param actions an action that's missing is unassigned.
 */
data class ControlScheme(
    val buttons: Map<Int, Int>,
    val hotkeyButton: Int?,
    val actions: Map<HotkeyAction, Binding>,
    val ffMode: FastForwardMode,
    val more: Map<Int, List<Int>> = emptyMap(),
) {
    fun gameBitFor(keyCode: Int): Int? =
        (buttons.entries.firstOrNull { it.value == keyCode } ?: more.entries.firstOrNull { keyCode in it.value })?.key

    /** Every key [bit] is on, the one in [buttons] first. */
    fun keysFor(bit: Int): List<Int> = listOfNotNull(buttons[bit]) + more[bit].orEmpty()

    private val gameKeys: Set<Int> get() = buttons.values.toSet() + more.values.flatten()

    /** Without [keyCode] on [bit], or null when that is the only key it has. */
    private fun dropKey(bit: Int, keyCode: Int): ControlScheme? {
        val left = keysFor(bit) - keyCode
        if (left.isEmpty()) return null
        return copy(buttons = buttons + (bit to left.first()), more = if (left.size == 1) more - bit else more + (bit to left.drop(1)))
    }

    fun singleActionFor(keyCode: Int): HotkeyAction? =
        actions.entries.firstOrNull { (it.value as? Binding.Single)?.keyCode == keyCode }?.key

    fun hotkeyActionFor(keyCode: Int): HotkeyAction? =
        actions.entries.firstOrNull { (it.value as? Binding.WithHotkey)?.keyCode == keyCode }?.key

    /** Puts [bit] on [keyCode] alone: other keys it had are free again. */
    fun assignButton(bit: Int, keyCode: Int): Change {
        if (keyCode == KeyEvent.KEYCODE_BACK) return Change.Refused(Refusal.BACK_KEY)
        val previous = buttons[bit] ?: return Change.Done(this, null)
        if (bit in more) {
            // One of its own: the others go. Another: that takes the place of the first.
            val alone = copy(more = more - bit)
            return if (keyCode in keysFor(bit)) Change.Done(alone.copy(buttons = buttons + (bit to keyCode)), null) else alone.assignButton(bit, keyCode)
        }
        if (previous == keyCode) return Change.Done(this, null)
        gameBitFor(keyCode)?.let { other ->
            if (keyCode in more[other].orEmpty()) {
                val next = dropKey(other, keyCode)!!
                return Change.Done(next.copy(buttons = next.buttons + (bit to keyCode)), Moved(keyCode, Target.Button(other), taken = true))
            }
            val next = copy(buttons = buttons + (bit to keyCode) + (other to previous))
            return Change.Done(next, Moved(previous, Target.Button(other)))
        }
        singleActionFor(keyCode)?.let { action ->
            val next = copy(buttons = buttons + (bit to keyCode), actions = actions + (action to Binding.Single(previous)))
            return Change.Done(next, Moved(previous, Target.Action(action)))
        }
        return Change.Done(copy(buttons = buttons + (bit to keyCode)), null)
    }

    /**
     * Puts [bit] on [keyCode] too, next to the keys it has. The key is taken from a hotkey action, or from a game button
     * that has others; a game button's only key is refused.
     */
    fun addButton(bit: Int, keyCode: Int): Change {
        if (keyCode == KeyEvent.KEYCODE_BACK) return Change.Refused(Refusal.BACK_KEY)
        if (bit !in buttons || keyCode in keysFor(bit)) return Change.Done(this, null)
        fun ControlScheme.plus() = copy(more = more + (bit to more[bit].orEmpty() + keyCode))
        gameBitFor(keyCode)?.let { other ->
            val next = dropKey(other, keyCode) ?: return Change.Refused(Refusal.WOULD_LEAVE_BUTTON_EMPTY)
            return Change.Done(next.plus(), Moved(keyCode, Target.Button(other), taken = true))
        }
        singleActionFor(keyCode)?.let { action ->
            return Change.Done(copy(actions = actions - action).plus(), Moved(0, Target.Action(action)))
        }
        return Change.Done(plus(), null)
    }

    /**
     * [binding] null unassigns [action]. For a [HotkeyAction.hotkeyOnly] action a single key
     * becomes hotkey button + that key, so it never takes a key away from the game.
     */
    fun assignAction(action: HotkeyAction, requested: Binding?): Change {
        if (requested == null) return Change.Done(copy(actions = actions - action), null)
        val binding = if (action.hotkeyOnly && requested is Binding.Single) {
            if (requested.keyCode == KeyEvent.KEYCODE_BACK) return Change.Refused(Refusal.BACK_KEY)
            if (hotkeyButton == null) return Change.Refused(Refusal.NEEDS_HOTKEY_BUTTON)
            Binding.WithHotkey(requested.keyCode)
        } else {
            requested
        }
        val key = binding.keyCode
        if (key == KeyEvent.KEYCODE_BACK) return Change.Refused(Refusal.BACK_KEY)
        if (key == hotkeyButton) return Change.Refused(Refusal.IS_HOTKEY_BUTTON)
        val previous = actions[action]
        if (previous == binding) return Change.Done(this, null)

        if (binding is Binding.Single) {
            gameBitFor(key)?.let { bit ->
                dropKey(bit, key)?.let { return Change.Done(it.copy(actions = actions + (action to binding)), Moved(key, Target.Button(bit), taken = true)) }
                val give = (previous as? Binding.Single)?.keyCode ?: return Change.Refused(Refusal.WOULD_LEAVE_BUTTON_EMPTY)
                val next = copy(buttons = buttons + (bit to give), actions = actions + (action to binding))
                return Change.Done(next, Moved(give, Target.Button(bit)))
            }
            singleActionFor(key)?.let { other -> return Change.Done(swapActions(action, binding, other, give(previous, binding)), moved(give(previous, binding), other)) }
        } else {
            hotkeyActionFor(key)?.let { other -> return Change.Done(swapActions(action, binding, other, give(previous, binding)), moved(give(previous, binding), other)) }
        }
        return Change.Done(copy(actions = actions + (action to binding)), null)
    }

    private fun swapActions(action: HotkeyAction, binding: Binding, other: HotkeyAction, give: Binding?): ControlScheme =
        copy(actions = (actions + (action to binding)).let { if (give != null) it + (other to give) else it - other })

    /** What the action that loses its key gets in return: this action's old binding, if it's the same kind. */
    private fun give(previous: Binding?, new: Binding): Binding? =
        previous?.takeIf { it::class == new::class }

    private fun moved(give: Binding?, other: HotkeyAction) = Moved(give?.keyCode ?: 0, Target.Action(other))

    /** Actions [setHotkeyButton] would unassign, so the page can ask first. */
    fun actionsUnassignedBy(keyCode: Int): List<HotkeyAction> =
        HotkeyAction.values().filter { actions[it]?.keyCode == keyCode }

    /** [keyCode] null means no hotkey button, which also drops every combo (they'd have nothing to hold). */
    fun setHotkeyButton(keyCode: Int?): Change {
        if (keyCode == KeyEvent.KEYCODE_BACK) return Change.Refused(Refusal.BACK_KEY)
        val kept = actions.filterValues { b ->
            if (keyCode == null) b !is Binding.WithHotkey else b.keyCode != keyCode
        }
        return Change.Done(copy(hotkeyButton = keyCode, actions = kept), null)
    }

    fun withFfMode(mode: FastForwardMode): ControlScheme = copy(ffMode = mode)

    /**
     * The default game buttons ([console]'s, for its own profile). A Single action on a key a default button now
     * uses becomes unassigned.
     */
    fun withDefaultButtons(console: com.khumam.gbaduo.emu.Console? = null): ControlScheme {
        val base = console?.let { defaultFor(it) } ?: DEFAULT
        val keys = base.buttons.values.toSet()
        return copy(buttons = base.buttons, more = emptyMap(), actions = actions.filterValues { !(it is Binding.Single && it.keyCode in keys) })
    }

    /** The default hotkey button (none), actions and fast-forward mode. A default on a key a game button uses stays unassigned. */
    fun withDefaultHotkeys(console: com.khumam.gbaduo.emu.Console? = null): ControlScheme {
        val base = console?.let { defaultFor(it) } ?: DEFAULT
        val used = gameKeys
        return copy(
            hotkeyButton = null,
            ffMode = base.ffMode,
            actions = base.actions.filterValues { !(it is Binding.Single && it.keyCode in used) },
        )
    }

    /** Only the game buttons [console] has (the GBA has no X or Y), so the rest of the pad is free for hotkeys. */
    fun onlyButtonsOf(console: com.khumam.gbaduo.emu.Console): ControlScheme =
        copy(buttons = buttons.filterKeys { it and console.keyMask != 0 }, more = more.filterKeys { it and console.keyMask != 0 })

    /** The game buttons a settings page lists, in order: the usual ones this scheme has, then the PS1's L2 and R2 (the N64's Z), and the N64's C-down and C-right. */
    val listedButtons: List<Int>
        get() = (GAME_BUTTONS + listOf(GbaKeys.L2, GbaKeys.R2, GbaKeys.L3, GbaKeys.R3)).filter { it in buttons }

    /**
     * The scheme as [console]'s game plays it; nothing is saved. The PS1 pad has L2 and R2 too: they go on the
     * controller's L2 and R2 (when no other game button uses them), and a quick menu or fast-forward that was on
     * those keys moves to the stick clicks, which the digital pad doesn't use.
     */
    fun forConsole(console: com.khumam.gbaduo.emu.Console): ControlScheme {
        // The N64's Z goes on L2 the same way (its C buttons are on the right stick, or X, Y and the stick clicks).
        val wanted = when (console) {
            com.khumam.gbaduo.emu.Console.PSX -> mapOf(GbaKeys.L2 to KeyEvent.KEYCODE_BUTTON_L2, GbaKeys.R2 to KeyEvent.KEYCODE_BUTTON_R2)
            com.khumam.gbaduo.emu.Console.N64 -> mapOf(GbaKeys.L2 to KeyEvent.KEYCODE_BUTTON_L2)
            else -> return this
        }
        val extra = wanted
            .filter { (bit, key) -> bit !in buttons && key !in buttons.values }
        if (extra.isEmpty()) return this
        val taken = extra.values.toSet()
        val spare = ArrayDeque(listOf(KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR)
            .filter { key -> key !in gameKeys && actions.values.none { it is Binding.Single && it.keyCode == key } })
        val moved = actions.mapNotNull { (action, binding) ->
            if (binding !is Binding.Single || binding.keyCode !in taken) action to binding
            else spare.removeFirstOrNull()?.let { action to Binding.Single(it) }
        }.toMap()
        // A key another button only has besides its own goes to the one just this console has.
        val others = more.mapValues { (_, keys) -> keys - taken }.filterValues { it.isNotEmpty() }
        return copy(buttons = buttons + extra, actions = moved, more = others)
    }

    companion object {
        /** A console's own profile as it starts when reset: the defaults as that console plays them. */
        fun defaultFor(console: com.khumam.gbaduo.emu.Console): ControlScheme = DEFAULT.forConsole(console).onlyButtonsOf(console)

        val DEFAULT = ControlScheme(
            buttons = mapOf(
                GbaKeys.A to KeyEvent.KEYCODE_BUTTON_A,
                GbaKeys.B to KeyEvent.KEYCODE_BUTTON_B,
                GbaKeys.X to KeyEvent.KEYCODE_BUTTON_X,
                GbaKeys.Y to KeyEvent.KEYCODE_BUTTON_Y,
                GbaKeys.L to KeyEvent.KEYCODE_BUTTON_L1,
                GbaKeys.R to KeyEvent.KEYCODE_BUTTON_R1,
                GbaKeys.START to KeyEvent.KEYCODE_BUTTON_START,
                GbaKeys.SELECT to KeyEvent.KEYCODE_BUTTON_SELECT,
                GbaKeys.UP to KeyEvent.KEYCODE_DPAD_UP,
                GbaKeys.DOWN to KeyEvent.KEYCODE_DPAD_DOWN,
                GbaKeys.LEFT to KeyEvent.KEYCODE_DPAD_LEFT,
                GbaKeys.RIGHT to KeyEvent.KEYCODE_DPAD_RIGHT,
            ),
            hotkeyButton = null,
            actions = mapOf(
                HotkeyAction.QUICK_MENU to Binding.Single(KeyEvent.KEYCODE_BUTTON_L2),
                HotkeyAction.FAST_FORWARD to Binding.Single(KeyEvent.KEYCODE_BUTTON_R2),
            ),
            ffMode = FastForwardMode.HOLD,
        )
    }
}
