package com.khumam.gbaduo.achievements

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import com.khumam.gbaduo.library.ui.Pixel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Behind the set complete card: a dimmed game area, slowly turning rays in [accent], and square
 * pixel sparkles that burst out from the middle and drift down. Still, without motion.
 */
class SetCompleteCelebration(context: Context, private val accent: Int, private val motion: Boolean) : View(context) {

    private class Spark(val angle: Double, val reach: Float, val size: Float, val color: Int, val delay: Float, val cross: Boolean)

    private val random = Random(7)
    private val sparkColors = listOf(Pixel.YELLOW, Pixel.YELLOW, Pixel.PINK, Pixel.MINT, Color.WHITE)
    private val sparks = List(48) { i ->
        Spark(
            angle = random.nextDouble() * 2 * PI,
            reach = 0.45f + random.nextFloat() * 0.55f,
            size = Pixel.dp(context, if (i % 3 == 0) 4f else 6f),
            color = sparkColors[i % sparkColors.size],
            delay = random.nextFloat(),
            cross = i % 7 == 0,
        )
    }
    private val dim = Paint().apply { color = 0x8C0A0619.toInt() }
    private val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sparkPaint = Paint()
    private val rays = Path()
    private var shaderSize = 0
    /** Seconds since the popup appeared. */
    private var time = 0f
    private val animator: ValueAnimator? = if (motion) ValueAnimator.ofFloat(0f, 60f).apply {
        duration = 60_000L
        interpolator = LinearInterpolator()
        addUpdateListener { time = it.animatedValue as Float; invalidate() }
    } else null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator?.start()
        if (!motion) time = 1.2f
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    fun stop() {
        animator?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2
        val cy = h / 2
        canvas.drawRect(0f, 0f, w, h, dim)

        val radius = max(w, h) * 0.75f
        if (shaderSize != width + height) {
            shaderSize = width + height
            val glow = (accent and 0x00FFFFFF) or (0x40 shl 24)
            val soft = (accent and 0x00FFFFFF) or (0x1C shl 24)
            rayPaint.shader = RadialGradient(cx, cy, radius, intArrayOf(glow, soft, Color.TRANSPARENT), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }
        // 20 wedges, a full turn every 40 seconds.
        rays.reset()
        val spin = time / 40f * 2 * PI
        val wedge = 2 * PI / 20
        for (i in 0 until 20) {
            val a = spin + i * wedge
            rays.moveTo(cx, cy)
            rays.lineTo(cx + (cos(a) * radius).toFloat(), cy + (sin(a) * radius).toFloat())
            rays.lineTo(cx + (cos(a + wedge * 0.4) * radius).toFloat(), cy + (sin(a + wedge * 0.4) * radius).toFloat())
            rays.close()
        }
        canvas.drawPath(rays, rayPaint)

        // Each sparkle flies out over ~0.8 s, then drifts down and fades; they come back in waves.
        val spread = max(w, h) * 0.55f
        for (s in sparks) {
            val t = if (motion) ((time - s.delay * 0.6f) % 3f) else 1.1f
            if (t < 0f) continue
            val out = 1f - (1f - minOf(t / 0.8f, 1f)).let { it * it }
            val x = cx + (cos(s.angle) * s.reach * spread * out * 1.15).toFloat()
            val y = cy + (sin(s.angle) * s.reach * spread * out * 0.75).toFloat() + max(0f, t - 0.8f) * Pixel.dp(context, 18f)
            val alpha = if (t < 2f) 1f else (1f - (t - 2f)).coerceIn(0f, 1f)
            sparkPaint.color = s.color
            sparkPaint.alpha = (alpha * 255).toInt()
            val half = s.size / 2
            if (s.cross) {
                val arm = s.size * 1.6f
                canvas.drawRect(x - half / 1.5f, y - arm, x + half / 1.5f, y + arm, sparkPaint)
                canvas.drawRect(x - arm, y - half / 1.5f, x + arm, y + half / 1.5f, sparkPaint)
            } else {
                canvas.drawRect(x - half, y - half, x + half, y + half, sparkPaint)
            }
        }
    }
}
