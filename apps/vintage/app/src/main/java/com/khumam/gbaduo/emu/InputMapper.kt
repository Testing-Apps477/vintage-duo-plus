package com.khumam.gbaduo.emu

import com.khumam.gbaduo.controls.ControlScheme
import com.khumam.gbaduo.controls.FastForwardMode
import com.khumam.gbaduo.controls.HotkeyAction
import java.util.concurrent.atomic.AtomicInteger

/** What [InputMapper.onKey] did with a key event. */
sealed interface KeyResult {
    /** Not ours: let the system handle it. */
    object Ignored : KeyResult

    /** Handled (a game key, or swallowed by a hotkey hold): nothing more to do. */
    object Consumed : KeyResult

    /**
     * A hotkey action to carry out. Never [HotkeyAction.FAST_FORWARD]: the mapper handles that itself.
     * [HotkeyAction.REWIND] comes once, as its button goes down; holding it is read with [InputMapper.rewind].
     */
    data class Action(val action: HotkeyAction) : KeyResult
}

/**
 * Routes key events through a [ControlScheme] into a GBA key bitmask and hotkey actions.
 * [onKey] and [releaseAll] are called from the main thread only; the emu thread reads
 * [keys] and [fastForward] each frame, so what it reads is `@Volatile`.
 *
 * Order for a key event: repeats, the hotkey button, any key while the hotkey button is
 * held (swallowed, or its combo action), keys swallowed earlier (their release), single-key
 * actions, game buttons. While the hotkey button is held nothing new reaches the game; a
 * hotkey button that's also a game button reaches it as a short tap when released alone.
 */
class InputMapper(
    private var scheme: ControlScheme = ControlScheme.DEFAULT,
    /** Monotonic nanoseconds; a test passes its own. */
    private val clock: () -> Long = System::nanoTime,
) {

    @Volatile private var pressed = 0

    /** The game keys held now: a game button on several of them stays down until the last is let go of. */
    private val gameKeys = mutableSetOf<Int>()

    /** `GbaKeys` bits held on the on-screen touch controller; added to the buttons' own. */
    @Volatile var touchKeys = 0
        // Screen labels are logical GBA buttons; physical controller remapping never changes them.
        set(value) { field = value and Console.current.keyMask }

    @Volatile private var ffHeld = false
    @Volatile private var ffToggled = false
    @Volatile private var touchFastForward = false
    @Volatile private var rewindHeld = false
    /** [clock] time until which a just-released rewind still counts as held; see [REWIND_RELEASE_GRACE_NANOS]. */
    @Volatile private var rewindGraceUntil = clock()

    fun setTouchFastForward(enabled: Boolean) { touchFastForward = enabled }

    private var hotkeyDown = false
    private var comboUsed = false
    private var ffKey: Int? = null
    private var rewindKey: Int? = null
    private val swallowed = mutableSetOf<Int>()

    private val tapFrames = AtomicInteger(0)
    @Volatile private var tapBit = 0

    fun onKey(keyCode: Int, down: Boolean, repeatCount: Int = 0): KeyResult {
        if (repeatCount > 0) {
            // Held, the slot hotkeys keep stepping: there are too many slots to press through one by one.
            if (down && hotkeyDown && keyCode in swallowed) {
                val held = scheme.hotkeyActionFor(keyCode)
                if (held == HotkeyAction.NEXT_SLOT || held == HotkeyAction.PREV_SLOT) return KeyResult.Action(held)
            }
            return if (handles(keyCode)) KeyResult.Consumed else KeyResult.Ignored
        }

        if (keyCode == scheme.hotkeyButton) {
            if (down) {
                hotkeyDown = true
                comboUsed = false
            } else if (hotkeyDown) {
                hotkeyDown = false
                val bit = scheme.gameBitFor(keyCode)
                if (!comboUsed && bit != null) {
                    tapBit = bit
                    tapFrames.set(TAP_FRAMES)
                }
            }
            return KeyResult.Consumed
        }

        if (down && hotkeyDown) {
            comboUsed = true
            swallowed += keyCode
            val action = scheme.hotkeyActionFor(keyCode) ?: return KeyResult.Consumed
            if (action == HotkeyAction.FAST_FORWARD) {
                fastForwardKey(keyCode, down = true)
                return KeyResult.Consumed
            }
            if (action == HotkeyAction.REWIND) rewindKeyChanged(keyCode, down = true)
            return KeyResult.Action(action)
        }

        if (!down && swallowed.remove(keyCode)) {
            if (keyCode == ffKey) fastForwardKey(keyCode, down = false)
            if (keyCode == rewindKey) rewindKeyChanged(keyCode, down = false)
            return KeyResult.Consumed
        }

        val action = scheme.singleActionFor(keyCode)
        if (action != null) {
            if (action == HotkeyAction.FAST_FORWARD) {
                fastForwardKey(keyCode, down)
                return KeyResult.Consumed
            }
            if (action == HotkeyAction.REWIND) rewindKeyChanged(keyCode, down)
            return if (down) KeyResult.Action(action) else KeyResult.Consumed
        }

        val bit = scheme.gameBitFor(keyCode) ?: return KeyResult.Ignored
        if (down) gameKeys += keyCode else gameKeys -= keyCode
        pressed = if (down || gameKeys.any { scheme.gameBitFor(it) == bit }) pressed or bit else pressed and bit.inv()
        return KeyResult.Consumed
    }

    /** The game button [keyCode] is mapped to (a `GbaKeys` bit), or null. */
    fun gameButton(keyCode: Int): Int? = scheme.gameBitFor(keyCode)

    private fun handles(keyCode: Int): Boolean =
        keyCode == scheme.hotkeyButton || hotkeyDown || keyCode in swallowed ||
            scheme.singleActionFor(keyCode) != null || scheme.gameBitFor(keyCode) != null

    private fun fastForwardKey(keyCode: Int, down: Boolean) {
        when (scheme.ffMode) {
            FastForwardMode.HOLD -> {
                ffHeld = down
                ffKey = if (down) keyCode else null
            }
            FastForwardMode.TOGGLE -> if (down) ffToggled = !ffToggled
        }
    }

    /** Rewind is held only, like RetroArch's: it lasts while its button is down (and [REWIND_RELEASE_GRACE_NANOS] after). */
    private fun rewindKeyChanged(keyCode: Int, down: Boolean) {
        if (!down && rewindHeld) rewindGraceUntil = clock() + REWIND_RELEASE_GRACE_NANOS
        rewindHeld = down
        rewindKey = if (down) keyCode else null
    }

    /**
     * Plays with [next] from now on (another controller, with a setup of its own, was picked up). Keys held on the old
     * one are lifted; the touch controller's are kept.
     */
    fun useScheme(next: ControlScheme) {
        scheme = next
        pressed = 0
        gameKeys.clear()
        ffHeld = false
        ffToggled = false
        hotkeyDown = false
        comboUsed = false
        ffKey = null
        rewindHeld = false
        rewindGraceUntil = clock()
        rewindKey = null
        swallowed.clear()
        tapFrames.set(0)
    }

    /**
     * Lifts every held key and forgets any hotkey hold. Call when the game window loses
     * focus (or the quick menu opens): the matching key-up may then go to another window,
     * which would leave the key stuck down.
     */
    fun releaseAll() {
        pressed = 0
        gameKeys.clear()
        ffHeld = false
        ffToggled = false
        touchKeys = 0
        touchFastForward = false
        hotkeyDown = false
        comboUsed = false
        ffKey = null
        rewindHeld = false
        rewindGraceUntil = clock()
        rewindKey = null
        swallowed.clear()
        tapFrames.set(0)
    }

    /** Emu thread, once per frame. Includes the hotkey button's tap for [TAP_FRAMES] calls after its release. */
    fun keys(): Int {
        val held = pressed or touchKeys
        if (tapFrames.get() > 0) {
            tapFrames.decrementAndGet()
            return held or tapBit
        }
        return held
    }

    /** UI/diagnostics must not consume the hotkey tap's three emulated frames. */
    fun peekKeys(): Int = pressed or touchKeys or if (tapFrames.get() > 0) tapBit else 0

    fun fastForward(): Boolean = ffHeld || ffToggled || touchFastForward

    /**
     * Emu thread: whether the rewind button is held now. A release counts only once the button has stayed up for
     * [REWIND_RELEASE_GRACE_NANOS]: an analog trigger (L2/R2 on most handhelds) sends a burst of up/down events while
     * it is held near its threshold, and every frame played forward between two of them was recorded and then had to be
     * rewound again, so the picture jittered back and forth and the rewind crawled.
     */
    fun rewind(): Boolean = rewindHeld || rewindGraceUntil - clock() > 0

    private companion object {
        const val TAP_FRAMES = 3

        /** About six frames: longer than a trigger's chatter, too short to notice as a late stop. */
        const val REWIND_RELEASE_GRACE_NANOS = 100_000_000L
    }
}
