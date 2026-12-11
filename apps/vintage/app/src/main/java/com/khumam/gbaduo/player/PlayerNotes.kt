package com.khumam.gbaduo.player

import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.StatePicture
import com.khumam.gbaduo.library.ui.Fonts
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.library.ui.PixelBoxDrawable

/**
 * Short notes over the game ("Saved to slot 2", with the slot's picture), top-left so they never meet the
 * RetroAchievements popups top-right. Same ink panel look. Fade only, no slide: the
 * game surface sits below the window, and the window drops the part of a view that
 * wasn't opaque when it was laid out, so the region is gathered again on show and remove.
 * A new note replaces the current one. Main thread only.
 */
class PlayerNotes(private val container: FrameLayout) {

    private val context = container.context
    private val motion = Pixel.motionEnabled(context)
    private var showing: View? = null

    private fun dp(v: Float) = (v * context.resources.displayMetrics.density).toInt()

    private fun label(text: String, color: Int = Pixel.ON_INK) = TextView(context).apply {
        this.text = text
        typeface = Fonts.body(context, 600)
        textSize = 14f
        setTextColor(color)
    }

    private fun box(view: View) {
        val box = PixelBoxDrawable(context, Pixel.INK, shadowDp = 4f, borderDp = 3f, border = Pixel.YELLOW)
        view.background = box
        view.setPadding(dp(12f), dp(8f), dp(12f) + box.shadow.toInt(), dp(8f) + box.shadow.toInt())
    }

    fun show(text: String) = put(label(text).also(::box), SHOWN_MS)

    /** [text] under a small [picture] of the game; with no picture, [noPicture] in an empty frame of the same size. */
    fun showPicture(text: String, picture: Bitmap?, noPicture: String) {
        val aspect = StatePicture.aspect(Console.current, picture?.width ?: 0, picture?.height ?: 0)
        val most = dp(PICTURE_DP)
        val width = if (aspect >= 1f) most else (most * aspect).toInt()
        val height = if (aspect >= 1f) (most / aspect).toInt() else most
        val frame: View = if (picture != null) ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            setImageBitmap(picture)
        } else label(noPicture, Pixel.ON_INK).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(Pixel.PURPLE_DARK)
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(frame, LinearLayout.LayoutParams(width, height).apply { topMargin = dp(4f) })
            addView(label(text), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(6f) })
        }
        put(column.also(::box), PICTURE_SHOWN_MS)
    }

    private fun put(view: View, shownMs: Long) {
        // Replacing a note (stepping through slots) swaps it in place: fading each one in would flicker.
        val fadeIn = motion && showing == null
        remove()
        view.alpha = if (fadeIn) 0f else 1f
        container.addView(view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START,
        ).apply { setMargins(dp(16f), dp(16f), 0, 0) })
        showing = view
        container.requestTransparentRegion(view)
        if (fadeIn) view.animate().alpha(1f).setDuration(FADE_MS).start()
        view.postDelayed({
            if (showing !== view) return@postDelayed
            if (motion) view.animate().alpha(0f).setDuration(FADE_MS).withEndAction { if (showing === view) remove() }.start()
            else remove()
        }, shownMs)
    }

    fun remove() {
        showing?.let {
            it.animate().cancel()
            container.removeView(it)
            container.requestTransparentRegion(container)
        }
        showing = null
    }

    private companion object {
        const val SHOWN_MS = 1500L
        /** Longer: a picture takes a moment to look at. */
        const val PICTURE_SHOWN_MS = 2500L
        /** The picture's longer side. */
        const val PICTURE_DP = 168f
        const val FADE_MS = 150L
    }
}
