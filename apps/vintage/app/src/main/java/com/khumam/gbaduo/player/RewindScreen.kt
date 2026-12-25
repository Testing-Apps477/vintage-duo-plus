package com.khumam.gbaduo.player

import android.app.Activity
import android.graphics.Rect
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import com.khumam.gbaduo.R
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.EmuThread
import com.khumam.gbaduo.emu.GbaKeys
import com.khumam.gbaduo.emu.RewindPicture
import com.khumam.gbaduo.emu.RewindShot

/**
 * Rewind the way Nintendo's classic game apps do it: the game pauses, the player looks through pictures of the last
 * moments ([RewindView], over the game's own view) and plays on from one, or cancels and is back where they were.
 * Nothing in the game changes until a moment is picked. Main thread only.
 */
class RewindScreen(
    private val activity: Activity,
    private val emu: EmuThread,
    private val gameView: View,
    /** Whether the game may run again once the screen closes (the app is in front, no menu is up). */
    private val mayResume: () -> Boolean,
    private val note: (Int) -> Unit,
    /** The game's own buttons of a key, as the player mapped them. */
    private val gameButton: (Int) -> Int?,
) {
    private val container = activity.findViewById<FrameLayout>(android.R.id.content)
    private var view: RewindView? = null
    private var shots: List<RewindShot<RewindPicture>> = emptyList()

    /** Asked for or open, or going back to the picked moment: buttons are for this screen, not the game. */
    var isShowing = false
        private set
    private var leaving = false

    /** The direction or shoulder button held, repeated at a steady pace (a pad's hat sends no repeats of its own). */
    private var heldAction: (() -> Unit)? = null
    private val repeat = object : Runnable {
        override fun run() {
            heldAction?.invoke() ?: return
            container.postDelayed(this, REPEAT_EVERY_MS)
        }
    }

    fun open() {
        if (isShowing) return
        isShowing = true
        leaving = false
        emu.paused = true
        emu.requestRewindShots { found -> activity.runOnUiThread { show(found) } }
    }

    private fun show(found: List<RewindShot<RewindPicture>>?) {
        if (!isShowing || view != null || activity.isFinishing || activity.isDestroyed) return
        if (found == null) {
            close()
            note(R.string.rewind_nothing_yet)
            return
        }
        shots = found
        val main = if (Console.current == Console.NDS) emu.mainScreen else 0
        val first = found.last().picture.screen(main)
        view = RewindView(activity,
            pictures = found.map { it.picture.screen(main) },
            secondsAgo = found.map { secondsAgo(it) },
            aspect = Console.current.displayAspect ?: (first.width.toFloat() / first.height),
            onPick = ::pick, onPlay = ::play, onCancel = ::cancel,
        ).also {
            container.addView(it, FrameLayout.LayoutParams(1, 1))
            container.viewTreeObserver.addOnGlobalLayoutListener(follow)
            place()
            container.requestTransparentRegion(it)
        }
    }

    private fun secondsAgo(shot: RewindShot<RewindPicture>) = (shots.last().frame - shot.frame) / emu.framesPerSecond

    /** Keeps the screen exactly over the game's view (it moves when the device is turned). */
    private val follow = ViewTreeObserver.OnGlobalLayoutListener { place() }

    private fun place() {
        val view = view ?: return
        val at = Rect(0, 0, gameView.width, gameView.height)
        runCatching { container.offsetDescendantRectToMyCoords(gameView, at) }
        val now = view.layoutParams as FrameLayout.LayoutParams
        if (now.width == at.width() && now.height == at.height() && now.leftMargin == at.left && now.topMargin == at.top) return
        view.layoutParams = FrameLayout.LayoutParams(at.width(), at.height()).apply { setMargins(at.left, at.top, 0, 0) }
    }

    private fun pick(index: Int) {
        val view = view ?: return
        if (leaving) return
        val before = view.selected
        view.selected = index
        // The DS's other screen, outside this view, shows the same moment.
        if (view.selected != before) emu.rewindPreview = shots[view.selected].picture
    }

    private fun move(by: Int) { view?.let { pick(it.selected + by) } }

    /** To the moment nearest to [JUMP_SECONDS] earlier (-1) or later (1), at least one step. */
    private fun jump(direction: Int) {
        val view = view ?: return
        val target = secondsAgo(shots[view.selected]) - direction * JUMP_SECONDS
        val nearest = shots.indices.minBy { kotlin.math.abs(secondsAgo(shots[it]) - target) }
        pick(if (nearest == view.selected) nearest + direction else nearest)
    }

    private fun play() {
        val view = view ?: return
        if (leaving) return
        val shot = shots[view.selected]
        if (shot.point == RewindShot.NOW) { cancel(); return }
        leaving = true
        release()
        emu.requestRewindTo(shot) { ok ->
            activity.runOnUiThread {
                if (!isShowing) return@runOnUiThread
                if (!ok) { close(); note(R.string.rewind_failed); return@runOnUiThread }
                // The game runs under the picked picture for a moment, so the one it left doesn't flash up.
                emu.rewindPreview = null
                if (mayResume()) emu.paused = false
                container.postDelayed({ if (leaving) close() }, SETTLE_MS)
            }
        }
    }

    fun cancel() {
        if (isShowing && !leaving) close()
    }

    private fun close() {
        release()
        view?.let {
            container.viewTreeObserver.removeOnGlobalLayoutListener(follow)
            container.removeView(it)
            container.requestTransparentRegion(container)
        }
        view = null
        shots = emptyList()
        emu.rewindPreview = null
        isShowing = false
        leaving = false
        if (mayResume()) emu.paused = false
    }

    private fun hold(action: () -> Unit) {
        release()
        action()
        heldAction = action
        container.postDelayed(repeat, REPEAT_START_MS)
    }

    /** Lets go of a held direction (the window lost focus, the screen closed). */
    fun release() {
        heldAction = null
        container.removeCallbacks(repeat)
    }

    /** A controller key while the screen is up; false only for keys that aren't the game's (volume). */
    fun onKey(code: Int, down: Boolean, repeatCount: Int): Boolean {
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE) return false
        if (repeatCount > 0) return true
        press(buttonOf(code) ?: return true, down)
        return true
    }

    private var touchKeys = 0

    /** What is held on the on-screen buttons, as [GbaKeys] bits. */
    fun onTouchKeys(keys: Int) {
        val changed = keys xor touchKeys
        touchKeys = keys
        for (bit in USED) if (changed and bit != 0) press(bit, keys and bit != 0)
    }

    private fun press(button: Int, down: Boolean) {
        if (!down) {
            if (button in HELD) release()
            return
        }
        when (button) {
            GbaKeys.LEFT -> hold { move(-1) }
            GbaKeys.RIGHT -> hold { move(1) }
            GbaKeys.L -> hold { jump(-1) }
            GbaKeys.R -> hold { jump(1) }
            GbaKeys.A -> play()
            GbaKeys.B -> cancel()
        }
    }

    /** The pad's own A, B, d-pad and shoulders, as in the app's menus; any other key by the game button it is mapped to. */
    private fun buttonOf(code: Int): Int? = when (code) {
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> GbaKeys.A
        KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> GbaKeys.B
        KeyEvent.KEYCODE_DPAD_LEFT -> GbaKeys.LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> GbaKeys.RIGHT
        KeyEvent.KEYCODE_BUTTON_L1 -> GbaKeys.L
        KeyEvent.KEYCODE_BUTTON_R1 -> GbaKeys.R
        else -> gameButton(code)
    }

    private companion object {
        const val JUMP_SECONDS = 5f
        const val REPEAT_START_MS = 350L
        const val REPEAT_EVERY_MS = 90L
        const val SETTLE_MS = 80L
        val HELD = listOf(GbaKeys.LEFT, GbaKeys.RIGHT, GbaKeys.L, GbaKeys.R)
        val USED = HELD + listOf(GbaKeys.A, GbaKeys.B)
    }
}
