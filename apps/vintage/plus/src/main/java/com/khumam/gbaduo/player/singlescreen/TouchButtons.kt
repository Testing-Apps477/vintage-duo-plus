package com.khumam.gbaduo.player.singlescreen

import com.khumam.gbaduo.emu.GbaKeys
import kotlin.math.abs
import kotlin.math.min

/** Pointer IDs, not MotionEvent indices: lifting one finger must not release another. */
internal class TouchButtons(private val onChanged: (Int) -> Unit) {
    private val pointers = HashMap<Int, Int>()
    var keys: Int = 0
        private set

    fun move(id: Int, mask: Int) {
        pointers[id] = mask and com.khumam.gbaduo.emu.Console.current.keyMask
        publish()
    }

    fun up(id: Int) {
        pointers.remove(id)
        publish()
    }

    fun clear() {
        pointers.clear()
        publish()
    }

    private fun publish() {
        val next = pointers.values.fold(0) { a, b -> a or b }
        if (keys != next) {
            keys = next
            onChanged(next)
        }
    }

    companion object {
        /** Shared drawing/hit bounds: A, B, X, Y in the SNES diamond, or B and A side by side; the space between is not a button. */
        fun faceBounds(width: Float, height: Float): List<Pair<Int, SingleScreenLayout.Rect>> {
            // Fit the portrait reference as one rigid shape. Window orientation
            // must not change the angle, spacing or relative button diameter.
            val referenceWidth = min(width, height * 1.2f / 1.1f)
            val referenceHeight = referenceWidth * 1.1f / 1.2f
            val x = (width - referenceWidth) / 2
            val y = (height - referenceHeight) / 2
            if (com.khumam.gbaduo.emu.Console.current == com.khumam.gbaduo.emu.Console.N64) return n64Face(x, y, referenceWidth, referenceHeight)
            val diamond = com.khumam.gbaduo.emu.Console.current.let { it == com.khumam.gbaduo.emu.Console.SNES || it == com.khumam.gbaduo.emu.Console.NDS || it == com.khumam.gbaduo.emu.Console.PSX || it == com.khumam.gbaduo.emu.Console.PSP }
            val size = if (diamond) min(referenceWidth * .32f, referenceHeight * .34f) else min(referenceWidth * .43f, referenceHeight * .53f)
            fun at(cx: Float, cy: Float) = SingleScreenLayout.Rect(cx - size / 2, cy - size / 2, size, size)
            if (!diamond) return listOf(GbaKeys.A to at(x + referenceWidth * .76f, y + referenceHeight * .28f),
                GbaKeys.B to at(x + referenceWidth * .25f, y + referenceHeight * .72f))
            return listOf(GbaKeys.A to at(x + referenceWidth * .82f, y + referenceHeight * .5f),
                GbaKeys.B to at(x + referenceWidth * .5f, y + referenceHeight * .82f),
                GbaKeys.X to at(x + referenceWidth * .5f, y + referenceHeight * .18f),
                GbaKeys.Y to at(x + referenceWidth * .18f, y + referenceHeight * .5f))
        }

        /**
         * The N64's right hand: the four yellow C buttons in a diamond up and to the right, the big blue A below them
         * and the green B to its left, as on the pad. C-up is X, C-left Y, C-down L3 and C-right R3 (Console.N64).
         */
        private fun n64Face(x: Float, y: Float, w: Float, h: Float): List<Pair<Int, SingleScreenLayout.Rect>> {
            fun at(fx: Float, fy: Float, size: Float) =
                SingleScreenLayout.Rect(x + w * fx - w * size / 2, y + h * fy - w * size / 2, w * size, w * size)
            val c = .17f
            return listOf(
                GbaKeys.X to at(.74f, .14f, c),
                GbaKeys.Y to at(.56f, .32f, c),
                GbaKeys.R3 to at(.91f, .32f, c),
                GbaKeys.L3 to at(.74f, .50f, c),
                GbaKeys.A to at(.46f, .74f, .28f),
                GbaKeys.B to at(.16f, .52f, .24f),
            )
        }

        fun direction(x: Float, y: Float): Int {
            if (abs(x) > 1 || abs(y) > 1 || (abs(x) < .22f && abs(y) < .22f)) return 0
            var mask = 0
            if (x < -.35f) mask = mask or GbaKeys.LEFT
            if (x > .35f) mask = mask or GbaKeys.RIGHT
            if (y < -.35f) mask = mask or GbaKeys.UP
            if (y > .35f) mask = mask or GbaKeys.DOWN
            return mask
        }
    }
}
