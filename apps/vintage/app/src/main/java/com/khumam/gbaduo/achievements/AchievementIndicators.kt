package com.khumam.gbaduo.achievements

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.khumam.gbaduo.library.ui.Fonts
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.library.ui.PixelBoxDrawable

/**
 * Small RetroAchievements indicators in the bottom-right corner of the game screen, driven by
 * rcheevos' own signals:
 * - Progress: when a measured achievement goes up ("3/8", "45%"), a chip with its badge, name
 *   and a bar shows briefly. rcheevos says when to hide it (about 2 seconds later).
 * - Challenge: when a challenge achievement becomes live (e.g. a no-damage boss fight starts),
 *   its badge shows with its name, then shrinks to the badge and a blinking dot, and stays until
 *   rcheevos hides it: unlocked, failed, or the game reset/closed.
 * Challenges sit in a row along the bottom; a progress chip stacks above them.
 * Same look as [AchievementPopups], smaller, and it follows the popup size and opacity settings.
 */
class AchievementIndicators(
    private val container: FrameLayout,
    /** Where the game screen sits inside [container]; null means the whole container. */
    private val gameArea: () -> Rect? = { null },
) : RetroAchievements.GameListener {

    private val context: Context = container.context
    private val motion = Pixel.motionEnabled(context)
    private val images = AchievementImages(java.io.File(context.cacheDir, "ra-badges"))
    private var scale = 1f

    private val corner = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.END
        clipChildren = false
        clipToPadding = false
        isClickable = false
    }
    private val challengeRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.BOTTOM or Gravity.END
        clipChildren = false
    }
    private var progressChip: View? = null
    private var progressHolder: ProgressViews? = null
    private val challenges = LinkedHashMap<Int, View>()
    private val blinkers = HashMap<Int, ValueAnimator>()
    private val layoutListener = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob ->
        if (l != ol || t != ot || r != or_ || b != ob) place()
    }
    private var attached = false

    private class ProgressViews(val badge: ImageView, val title: TextView, val count: TextView, val bar: View, val barTrack: View)

    fun attach() {
        if (attached) return
        attached = true
        corner.addView(challengeRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ))
        container.addView(corner, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END,
        ))
        container.addOnLayoutChangeListener(layoutListener)
        place()
        RetroAchievements.addGameListener(this)
    }

    fun detach() {
        if (!attached) return
        attached = false
        RetroAchievements.removeGameListener(this)
        container.removeOnLayoutChangeListener(layoutListener)
        clearAll()
        container.removeView(corner)
        corner.removeAllViews()
        images.close()
    }

    override fun onGameLoaded(title: String?, total: Int, unlocked: Int, imageUrl: String?, error: String?) {
        // A new session starts clean; rcheevos re-sends anything that is live.
        clearAll()
    }

    override fun onEvent(type: Int, title: String?, description: String?, points: Int, badgeUrl: String?) {}

    override fun onIndicator(type: Int, id: Int, title: String?, progress: String?, badgeUrl: String?) {
        when (type) {
            RetroAchievements.INDICATOR_PROGRESS_SHOW -> showProgress(title, progress, badgeUrl)
            RetroAchievements.INDICATOR_PROGRESS_HIDE -> hideProgress()
            RetroAchievements.INDICATOR_CHALLENGE_SHOW -> showChallenge(id, title, badgeUrl)
            RetroAchievements.INDICATOR_CHALLENGE_HIDE -> hideChallenge(id)
        }
    }

    // ---- progress ----------------------------------------------------------------------

    private fun showProgress(title: String?, progress: String?, badgeUrl: String?) {
        scale = AchievementPopupStyle.size(context).scale
        val views = progressHolder ?: buildProgress().also { (chip, holder) ->
            progressChip = chip
            progressHolder = holder
            corner.addView(chip, 0, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = if (challenges.isEmpty()) 0 else dp(8f) })
            fadeIn(chip)
        }.second
        views.title.text = title ?: ""
        views.count.text = progress ?: ""
        val fraction = progressFraction(progress)
        views.barTrack.visibility = if (fraction == null) View.GONE else View.VISIBLE
        if (fraction != null) {
            val full = dp(84f)
            views.bar.layoutParams = views.bar.layoutParams.apply { width = (full * fraction).toInt().coerceIn(0, full) }
        }
        if (badgeUrl != null) images.load(views.badge, badgeUrl) else views.badge.setImageResource(com.khumam.gbaduo.R.drawable.retroachievements_mark)
        val chip = progressChip!!
        chip.animate().cancel()
        chip.alpha = 1f
        // A safety net if the hide never comes (rcheevos normally sends it ~2 seconds after).
        chip.removeCallbacks(progressTimeout)
        chip.postDelayed(progressTimeout, PROGRESS_FALLBACK_MS)
        settle()
    }

    private val progressTimeout = Runnable { hideProgress() }

    private fun hideProgress() {
        val chip = progressChip ?: return
        progressChip = null
        progressHolder = null
        chip.removeCallbacks(progressTimeout)
        fadeOut(chip) { corner.removeView(chip); settle() }
    }

    private fun buildProgress(): Pair<View, ProgressViews> {
        val panel = panel().apply { setPadding(dp(6f), dp(6f), dp(10f) + shadowOf(this), dp(6f) + shadowOf(this)) }
        val badge = badgeView(Pixel.ON_INK_SOFT)
        panel.addView(badge.first)
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(label(context.getString(com.khumam.gbaduo.R.string.ra_progress)))
        val title = titleText()
        column.addView(title)
        val countRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val count = TextView(context).apply {
            typeface = Fonts.body(context, 600)
            textSize = 13f * scale
            setTextColor(Pixel.ON_INK)
            includeFontPadding = true
            maxLines = 1
        }
        countRow.addView(count)
        val track = FrameLayout(context).apply {
            background = PixelBoxDrawable(context, Pixel.PURPLE_DARK, shadowDp = 0f, borderDp = 1f * scale, border = 0xFF000000.toInt())
        }
        val bar = View(context).apply { setBackgroundColor(Pixel.MINT) }
        track.addView(bar, FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT))
        countRow.addView(track, LinearLayout.LayoutParams(dp(84f), dp(6f)).apply { marginStart = dp(6f) })
        column.addView(countRow)
        panel.addView(column, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { marginStart = dp(8f) })
        return panel to ProgressViews(badge.second, title, count, bar, track)
    }

    // ---- challenges --------------------------------------------------------------------

    private fun showChallenge(id: Int, title: String?, badgeUrl: String?) {
        if (challenges.containsKey(id)) return
        scale = AchievementPopupStyle.size(context).scale
        val panel = panel().apply { setPadding(dp(3f), dp(3f), dp(3f) + shadowOf(this), dp(3f) + shadowOf(this)) }
        val (badgeBox, image) = badgeView(Pixel.YELLOW)
        val dot = View(context).apply {
            background = PixelBoxDrawable(context, Pixel.CORAL, shadowDp = 0f, borderDp = 2f * scale, border = 0xFF000000.toInt())
        }
        badgeBox.addView(dot, FrameLayout.LayoutParams(dp(9f), dp(9f), Gravity.TOP or Gravity.END))
        panel.addView(badgeBox)
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(label(context.getString(com.khumam.gbaduo.R.string.ra_challenge_on)))
        column.addView(titleText().apply { text = title ?: "" })
        panel.addView(column, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { marginStart = dp(8f); marginEnd = dp(7f) })
        if (badgeUrl != null) images.load(image, badgeUrl)

        challenges[id] = panel
        // Newest on the left; the first one keeps the corner.
        challengeRow.addView(panel, 0, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { marginEnd = if (challengeRow.childCount == 0) 0 else dp(6f) })
        fadeIn(panel)
        // Show the name long enough to read, then shrink to just the badge.
        panel.postDelayed({
            if (challenges[id] === panel) {
                column.visibility = View.GONE
                settle()
            }
        }, CHALLENGE_NAME_MS)
        if (motion) {
            blinkers[id] = ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, 0.15f).apply {
                duration = 600
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { container.requestTransparentRegion(dot) }
                start()
            }
        }
        updateProgressSpacing()
        settle()
    }

    private fun hideChallenge(id: Int) {
        val view = challenges.remove(id) ?: return
        blinkers.remove(id)?.cancel()
        fadeOut(view) {
            challengeRow.removeView(view)
            // The rightmost one never has a gap after it.
            (challengeRow.getChildAt(challengeRow.childCount - 1)?.layoutParams as? LinearLayout.LayoutParams)?.marginEnd = 0
            updateProgressSpacing()
            settle()
        }
    }

    private fun updateProgressSpacing() {
        val chip = progressChip ?: return
        (chip.layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = if (challenges.isEmpty()) 0 else dp(8f)
        chip.requestLayout()
    }

    // ---- shared pieces -----------------------------------------------------------------

    private fun clearAll() {
        blinkers.values.forEach { it.cancel() }
        blinkers.clear()
        challenges.clear()
        challengeRow.removeAllViews()
        progressChip?.let {
            it.removeCallbacks(progressTimeout)
            it.animate().cancel()
            corner.removeView(it)
        }
        progressChip = null
        progressHolder = null
        settle()
    }

    private fun panel() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isBaselineAligned = false
        val alpha = AchievementPopupStyle.alpha(AchievementPopupStyle.opacity(context))
        val fill = (Pixel.INK and 0x00FFFFFF) or (alpha shl 24)
        background = PixelBoxDrawable(context, fill, shadowDp = 3f * scale, borderDp = 2f * scale, border = Pixel.YELLOW)
    }

    private fun shadowOf(view: View) = ((view.background as? PixelBoxDrawable)?.shadow ?: 0f).toInt()

    /** A framed badge: the box (for overlays like the challenge dot) and its image. */
    private fun badgeView(border: Int): Pair<FrameLayout, ImageView> {
        val box = FrameLayout(context)
        val image = ImageView(context).apply {
            background = PixelBoxDrawable(context, Pixel.PURPLE_DARK, shadowDp = 0f, borderDp = 2f * scale, border = border)
            setPadding(dp(2f), dp(2f), dp(2f), dp(2f))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(com.khumam.gbaduo.R.drawable.retroachievements_mark)
        }
        box.addView(image, FrameLayout.LayoutParams(dp(34f), dp(34f)))
        return box to image
    }

    private fun label(text: String) = TextView(context).apply {
        this.text = text.uppercase()
        typeface = Fonts.display(context, bold = true)
        textSize = 9f * scale
        letterSpacing = 0.1f
        setTextColor(Pixel.YELLOW)
        maxLines = 1
        includeFontPadding = true
    }

    private fun titleText() = TextView(context).apply {
        typeface = Fonts.body(context, 600)
        textSize = 11f * scale
        setTextColor(Pixel.ON_INK)
        maxWidth = dp(150f)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        includeFontPadding = true
    }

    private fun fadeIn(view: View) {
        view.alpha = if (motion) 0f else 1f
        view.animate().alpha(1f).setDuration(if (motion) 180L else 0L)
            .setUpdateListener { container.requestTransparentRegion(view) }
            .withEndAction { container.requestTransparentRegion(view) }
            .start()
    }

    private fun fadeOut(view: View, then: () -> Unit) {
        view.animate().cancel()
        view.animate().alpha(0f).setDuration(if (motion) 180L else 0L)
            .setUpdateListener(null)
            .withEndAction { then() }
            .start()
    }

    /** Re-anchor after a change and let the window keep the new pixels over the game surface. */
    private fun settle() {
        place()
        corner.requestLayout()
        container.requestTransparentRegion(container)
    }

    /** Pins the corner to the game screen's bottom-right, clear of any display cutout. */
    private fun place() {
        val params = corner.layoutParams as? FrameLayout.LayoutParams ?: return
        val width = container.width
        val height = container.height
        if (width <= 0 || height <= 0) return
        val area = gameArea()?.takeIf { it.width() > 0 && it.height() > 0 } ?: Rect(0, 0, width, height)
        val cutout = container.rootWindowInsets?.displayCutout
        val margin = dp(10f)
        val right = maxOf(width - area.right, cutout?.safeInsetRight ?: 0) + margin
        val bottom = maxOf(height - area.bottom, cutout?.safeInsetBottom ?: 0) + margin
        if (params.rightMargin != right || params.bottomMargin != bottom) {
            params.rightMargin = right
            params.bottomMargin = bottom
            corner.layoutParams = params
        }
    }

    private fun dp(v: Float) = Pixel.dp(context, v * scale).toInt()

    companion object {
        private const val CHALLENGE_NAME_MS = 2500L
        private const val PROGRESS_FALLBACK_MS = 4000L

        /** "3/8" -> 0.375, "45%" -> 0.45; null when it isn't one of those. */
        fun progressFraction(progress: String?): Float? {
            val text = progress?.replace(",", "")?.trim() ?: return null
            if (text.endsWith("%")) {
                return text.dropLast(1).trim().toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f)
            }
            val parts = text.split("/")
            if (parts.size != 2) return null
            val done = parts[0].trim().toFloatOrNull() ?: return null
            val total = parts[1].trim().toFloatOrNull()?.takeIf { it > 0f } ?: return null
            return (done / total).coerceIn(0f, 1f)
        }
    }
}
