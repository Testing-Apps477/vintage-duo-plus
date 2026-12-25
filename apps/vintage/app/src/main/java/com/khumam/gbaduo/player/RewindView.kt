package com.khumam.gbaduo.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.khumam.gbaduo.library.ui.Fonts
import com.khumam.gbaduo.library.ui.Pixel
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The rewind screen's picture: the chosen moment large, and below it a strip of small pictures (older to the left) with
 * the chosen one in the middle, how long ago it was, where it is in the history, and the buttons. Drawn over the game,
 * which is paused. Drag the strip or tap a picture to move; tap a button's label to press it.
 */
@SuppressLint("ViewConstructor")
class RewindView(
    context: Context,
    /** Oldest first; the last one is the game as it is now. */
    private val pictures: List<Bitmap>,
    /** How long before now each one was, in seconds. */
    private val secondsAgo: List<Float>,
    /** The pictures' shape on screen, width / height. */
    private val aspect: Float,
    private val onPick: (Int) -> Unit,
    private val onPlay: () -> Unit,
    private val onCancel: () -> Unit,
) : View(context) {

    /** The chosen moment. */
    var selected = pictures.lastIndex
        set(value) {
            field = value.coerceIn(0, pictures.lastIndex)
            contentDescription = label(secondsAgo[field])
            invalidate()
        }

    private val fill = Paint()
    private val line = Paint().apply { style = Paint.Style.STROKE }
    private val sharp = Paint() // no filtering: game pixels stay square
    private val dimmed = Paint().apply { colorFilter = android.graphics.LightingColorFilter(0xFF9E9E9E.toInt(), 0) }
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.display(context); textAlign = Paint.Align.CENTER }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.body(context, 500) }

    private val big = RectF()
    private val strip = RectF()
    private val box = RectF()
    private var panelTop = 0f
    private var panelHeight = 0f
    private var thumbW = 0f
    private var chosenW = 0f
    private var gap = 0f

    /** Where the A and B labels were drawn. */
    private val playArea = RectF()
    private val cancelArea = RectF()

    init {
        setBackgroundColor(0xFF000000.toInt()) // opaque, over the game's surface
        contentDescription = label(secondsAgo[selected])
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        panelHeight = minOf(h * 0.334f, w * 0.25f)
        panelTop = h - panelHeight
        val margin = panelTop * 0.04f
        val height = minOf(panelTop - margin * 2, (w - margin * 2) / aspect)
        val width = height * aspect
        big.set((w - width) / 2, (panelTop - height) / 2, (w + width) / 2, (panelTop + height) / 2)
        strip.set(0f, panelTop + panelHeight * 0.19f, w.toFloat(), panelTop + panelHeight * 0.70f)
        chosenW = strip.height() * aspect
        thumbW = chosenW * THUMB
        gap = thumbW * 0.1f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val edge = width * 0.0035f
        fill.color = shade(Pixel.INK, 0.65f)
        canvas.drawRect(0f, 0f, width.toFloat(), panelTop, fill)
        canvas.drawBitmap(pictures[selected], null, big, sharp)
        frame(canvas, big, Pixel.PURPLE_LIGHT, edge * 1.3f, outside = true)

        fill.color = Pixel.INK
        canvas.drawRect(0f, panelTop, width.toFloat(), height.toFloat(), fill)
        fill.color = Pixel.PURPLE_LIGHT
        canvas.drawRect(0f, panelTop, width.toFloat(), panelTop + edge, fill)

        title.color = Pixel.YELLOW
        title.textSize = panelHeight * 0.115f
        canvas.drawText(label(secondsAgo[selected]).uppercase(), width / 2f, panelTop + panelHeight * 0.145f, title)

        val around = ((width / 2f) / (thumbW + gap)).toInt() + 1
        for (i in maxOf(0, selected - around)..minOf(pictures.lastIndex, selected + around)) {
            place(i, box)
            canvas.drawBitmap(pictures[i], null, box, if (i == selected) sharp else dimmed)
            frame(canvas, box, if (i == selected) Pixel.YELLOW else Pixel.PURPLE, if (i == selected) edge * 1.4f else edge * 0.7f)
        }

        val left = width * 0.12f
        val right = width * 0.88f
        val at = if (pictures.size < 2) right else left + (right - left) * selected / pictures.lastIndex
        val top = panelTop + panelHeight * 0.75f
        val bar = panelHeight * 0.03f
        fill.color = Pixel.PURPLE_DARK
        canvas.drawRect(left, top, right, top + bar, fill)
        fill.color = Pixel.PURPLE_LIGHT
        canvas.drawRect(left, top, at, top + bar, fill)
        fill.color = Pixel.YELLOW
        canvas.drawRect(at - bar * 0.6f, top - bar * 0.7f, at + bar * 0.6f, top + bar * 1.7f, fill)

        drawButtons(canvas)
    }

    private fun drawButtons(canvas: Canvas) {
        body.textSize = panelHeight * 0.093f
        val pad = body.textSize * 0.4f
        val space = body.textSize * 1.3f
        fun widthOf(b: Pair<String, String>) = body.measureText(b.first) + pad * 3 + body.measureText(b.second)
        val total = BUTTONS.sumOf { widthOf(it).toDouble() }.toFloat() + space * (BUTTONS.size - 1)
        if (total > width * 0.96f) body.textSize *= width * 0.96f / total
        val scale = minOf(1f, width * 0.96f / total)
        val height = panelHeight * 0.125f
        val top = panelTop + panelHeight * 0.845f
        val baseline = top + height / 2 - (body.ascent() + body.descent()) / 2
        var x = (width - total * scale) / 2
        BUTTONS.forEachIndexed { index, button ->
            val start = x
            val key = body.measureText(button.first) + pad * scale * 2
            fill.color = Pixel.YELLOW
            canvas.drawRect(x, top, x + key, top + height, fill)
            body.color = Pixel.INK
            canvas.drawText(button.first, x + pad * scale, baseline, body)
            x += key + pad * scale
            body.color = Pixel.ON_INK
            canvas.drawText(button.second, x, baseline, body)
            x += body.measureText(button.second)
            val touch = space * scale / 2
            if (index == PLAY) playArea.set(start - touch, strip.bottom, x + touch, this.height.toFloat())
            if (index == CANCEL) cancelArea.set(start - touch, strip.bottom, x + touch, this.height.toFloat())
            x += space * scale
        }
    }

    /** Where picture [index] is on the strip. */
    private fun place(index: Int, out: RectF) {
        val steps = index - selected
        val w = if (steps == 0) chosenW else thumbW
        val h = if (steps == 0) strip.height() else strip.height() * THUMB
        val away = if (steps == 0) 0f else (chosenW + thumbW) / 2 + gap + (abs(steps) - 1) * (thumbW + gap)
        val x = width / 2f + if (steps < 0) -away else away
        out.set(x - w / 2, strip.centerY() - h / 2, x + w / 2, strip.centerY() + h / 2)
    }

    private fun frame(canvas: Canvas, rect: RectF, color: Int, size: Float, outside: Boolean = false) {
        line.color = color
        line.strokeWidth = size
        val by = if (outside) -size / 2 else size / 2
        canvas.drawRect(rect.left + by, rect.top + by, rect.right - by, rect.bottom - by, line)
    }

    private var downX = 0f
    private var downSelected = 0
    private var onStrip = false
    private var dragging = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downSelected = selected
                onStrip = event.y >= strip.top && event.y < strip.bottom
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (onStrip) {
                val moved = event.x - downX
                if (abs(moved) > android.view.ViewConfiguration.get(context).scaledTouchSlop) dragging = true
                if (dragging) onPick(downSelected - (moved / (thumbW + gap)).roundToInt())
            }
            MotionEvent.ACTION_UP -> if (!dragging) when {
                onStrip -> pictures.indices.firstOrNull { place(it, box); box.contains(event.x, event.y) }?.let(onPick)
                playArea.contains(event.x, event.y) && playArea.contains(downX, event.y) -> onPlay()
                cancelArea.contains(event.x, event.y) && cancelArea.contains(downX, event.y) -> onCancel()
            }
        }
        return true
    }

    internal companion object {
        /** The other pictures' size beside the chosen one. */
        private const val THUMB = 0.74f
        private const val PLAY = 2
        private const val CANCEL = 3
        private val BUTTONS = listOf("\u2190 \u2192" to "Move", "L R" to "Jump 5 s", "A" to "Play from here", "B" to "Cancel")

        fun label(seconds: Float): String {
            if (seconds <= 0f) return "Now"
            val tenths = (seconds * 2).roundToInt() * 5 // to the half second
            if (tenths >= 600) {
                val whole = tenths / 10
                return "${whole / 60} min ${whole % 60} s ago"
            }
            val number = if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.5"
            return if (tenths == 10) "1 second ago" else "$number seconds ago"
        }

        private fun shade(color: Int, by: Float): Int = android.graphics.Color.rgb(
            (android.graphics.Color.red(color) * by).toInt(),
            (android.graphics.Color.green(color) * by).toInt(),
            (android.graphics.Color.blue(color) * by).toInt())
    }
}
