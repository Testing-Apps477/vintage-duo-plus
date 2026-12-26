package com.khumam.gbaduo.controls

import android.content.Context
import com.khumam.gbaduo.emu.GbaKeys
import kotlin.math.atan2
import kotlin.math.hypot

/** Settings > Controller > Touch controller: off by default. Read as a game starts. */
object TouchControlsSettings {
    private const val PREFS = "controls"
    private const val KEY = "touch_overlay"

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }
}

/**
 * Where the on-screen SNES buttons sit on a landscape screen of [width] × [height] px, and
 * which `GbaKeys` bits a touch at a point presses. Pure (no Android types), so it is unit tested.
 *
 * D-pad bottom-left, A, B, X and Y bottom-right (the SNES diamond), L and R in the top
 * corners, Select and Start along the bottom middle, and a small menu button under L. The PS1 has its
 * shapes in the diamond (Triangle on top, Circle right, Cross bottom, Square left), and L2|L1 and R1|R2 up top.
 * [density] is px per dp.
 */
class TouchLayout(val width: Float, val height: Float, density: Float) {

    /** A round button. */
    data class Round(val bits: Int, val label: String, val cx: Float, val cy: Float, val r: Float)

    /** A rounded-rectangle button (shoulders, Select/Start). */
    data class Pill(val bits: Int, val label: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val cx get() = (left + right) / 2
        val cy get() = (top + bottom) / 2
    }

    val margin = 20f * density
    /** Face-button radius. */
    val r = (height * 0.075f).coerceIn(26f * density, 40f * density)

    /** D-pad: centre and half the cross's span. */
    val dpadR = r * 2.3f
    val dpadX = margin + dpadR
    val dpadY = height - margin - dpadR

    private val console = com.khumam.gbaduo.emu.Console.current
    private val psx = console == com.khumam.gbaduo.emu.Console.PSX
    /** The PlayStation's shapes instead of letters. */
    private val shapes = psx || console == com.khumam.gbaduo.emu.Console.PSP
    private val diamond = console == com.khumam.gbaduo.emu.Console.SNES || console == com.khumam.gbaduo.emu.Console.NDS || shapes

    // The SNES diamond: X on top, A right, B bottom, Y left. The GBA and NES: B and A side by side, A higher.
    private val faceR = if (diamond) r * 0.82f else r
    private val faceStep = r * 1.3f
    private val faceX = width - margin - faceStep - faceR
    val a = if (diamond) Round(GbaKeys.A, if (shapes) "○" else "A", faceX + faceStep, dpadY, faceR)
        else Round(GbaKeys.A, "A", width - margin - r, dpadY - r * 0.75f, r)
    val b = if (diamond) Round(GbaKeys.B, if (shapes) "✕" else "B", faceX, dpadY + faceStep, faceR)
        else Round(GbaKeys.B, "B", width - margin - r * 3.4f, dpadY + r * 0.75f, r)
    val xButton = Round(GbaKeys.X, if (shapes) "△" else "X", faceX, dpadY - faceStep, faceR)
    val yButton = Round(GbaKeys.Y, if (shapes) "□" else "Y", faceX - faceStep, dpadY, faceR)
    private val face = if (diamond) listOf(a, b, xButton, yButton) else listOf(a, b)
    val menu = Round(MENU, "≡", margin + r * 0.7f, margin + r * 1.5f + r * 0.6f + 12f * density, r * 0.6f)

    private val shoulderW = if (psx) r * 2.6f else r * 3.4f
    private val shoulderH = if (psx) r * 1.3f else r * 1.5f
    private val shoulderGap = r * 0.3f
    // The NES has no shoulder buttons: there they are turbo B and turbo A (core.c).
    private val nes = console == com.khumam.gbaduo.emu.Console.NES
    // The PS1: L2 and R2 outside, L1 and R1 nearer the middle, as the pad's shoulders read from the front.
    private val innerOffset = if (psx) shoulderW + shoulderGap else 0f
    val l = Pill(GbaKeys.L, if (nes) "TURBO B" else if (psx) "L1" else "L", margin + innerOffset, margin, margin + innerOffset + shoulderW, margin + shoulderH)
    val rShoulder = Pill(GbaKeys.R, if (nes) "TURBO A" else if (psx) "R1" else "R",
        width - margin - innerOffset - shoulderW, margin, width - margin - innerOffset, margin + shoulderH)
    private val l2 = Pill(GbaKeys.L2, "L2", margin, margin, margin + shoulderW, margin + shoulderH)
    private val r2 = Pill(GbaKeys.R2, "R2", width - margin - shoulderW, margin, width - margin, margin + shoulderH)

    private val smallW = r * 2.2f
    private val smallH = r * 0.85f
    private val smallGap = r * 0.4f
    private val smallBottom = height - margin * 0.6f
    val select = Pill(GbaKeys.SELECT, "SELECT", width / 2 - smallGap / 2 - smallW, smallBottom - smallH, width / 2 - smallGap / 2, smallBottom)
    val start = Pill(GbaKeys.START, "START", width / 2 + smallGap / 2, smallBottom - smallH, width / 2 + smallGap / 2 + smallW, smallBottom)

    val rounds = face + menu
    val pills = if (psx) listOf(l, l2, rShoulder, r2, select, start) else listOf(l, rShoulder, select, start)

    /** The bits a finger at ([x], [y]) presses, including [MENU]; 0 for empty space. */
    fun hit(x: Float, y: Float): Int {
        dpad(x, y).let { if (it != 0) return it }
        val onFace = face.fold(0) { bits, button -> if (hypot(x - button.cx, y - button.cy) <= button.r * ROUND_SLOP) bits or button.bits else bits }
        if (onFace != 0) return onFace
        if (hypot(x - menu.cx, y - menu.cy) <= menu.r * ROUND_SLOP) return MENU
        val pad = r * 0.3f
        for (p in pills) {
            if (x >= p.left - pad && x <= p.right + pad && y >= p.top - pad && y <= p.bottom + pad) return p.bits
        }
        return 0
    }

    /** Eight-way: each direction owns a 45° slice, so diagonals are two bits. Nothing near the very centre. */
    private fun dpad(x: Float, y: Float): Int {
        val dx = x - dpadX
        val dy = y - dpadY
        val dist = hypot(dx, dy)
        if (dist > dpadR * DPAD_REACH || dist < dpadR * DPAD_DEAD) return 0
        // 0° = right, counter-clockwise, screen y flipped so up is positive.
        var deg = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble()))
        if (deg < 0) deg += 360.0
        return when (((deg + 22.5) / 45.0).toInt() % 8) {
            0 -> GbaKeys.RIGHT
            1 -> GbaKeys.RIGHT or GbaKeys.UP
            2 -> GbaKeys.UP
            3 -> GbaKeys.UP or GbaKeys.LEFT
            4 -> GbaKeys.LEFT
            5 -> GbaKeys.LEFT or GbaKeys.DOWN
            6 -> GbaKeys.DOWN
            else -> GbaKeys.DOWN or GbaKeys.RIGHT
        }
    }

    companion object {
        /** Not a GBA key: the button that opens the quick menu. */
        const val MENU = 1 shl 16
        const val GAME_BITS = 0x3FF

        private const val ROUND_SLOP = 1.25f
        private const val DPAD_REACH = 1.3f
        private const val DPAD_DEAD = 0.18f
    }
}
