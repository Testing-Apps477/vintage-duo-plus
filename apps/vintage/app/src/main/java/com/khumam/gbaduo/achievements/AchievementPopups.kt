package com.khumam.gbaduo.achievements

import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.khumam.gbaduo.R
import com.khumam.gbaduo.library.ui.Fonts
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.library.ui.PixelBoxDrawable

/**
 * RetroAchievements popups at the top centre of the game screen, one at a time: unlocks, the
 * "X of Y unlocked" summary when a game starts, and connection notes. Same look as the
 * library: ink panel, yellow rim, hard shadow, Silkscreen label, Plex Mono text.
 */
class AchievementPopups(
    private val container: FrameLayout,
    /** This game's play time so far in milliseconds, for the set complete popup's stats. */
    private val playtime: () -> Long = { 0L },
    /**
     * Where the game screen sits inside [container], in its coordinates; null means the whole
     * container. SS passes its game area so popups stay on the game half, not the companion.
     */
    private val gameArea: () -> Rect? = { null },
) : RetroAchievements.GameListener {

    private val context: Context = container.context
    private val queue = ArrayDeque<Popup>()
    private var showing: View? = null
    private var announcedUser: String? = null
    private val accountListener: (RetroAchievements.State) -> Unit = { state ->
        if (state is RetroAchievements.State.LoggedIn && announcedUser != state.username) {
            announcedUser = state.username
            enqueue(Popup("RetroAchievements", "Signed in", state.displayName, 0, null, 2800))
        }
    }
    private val easeOut = PathInterpolator(0.25f, 1f, 0.5f, 1f)
    private val motion = Pixel.motionEnabled(context)
    private val images = AchievementImages(java.io.File(context.cacheDir, "ra-badges"))
    /** The chosen popup size, read as each popup is shown so a settings change applies to the next. */
    private var scale = 1f

    private data class Popup(
        val label: String,
        val title: String,
        val detail: String?,
        val points: Int,
        val imageUrl: String?,
        val millis: Long,
        /** Unlocks play the unlock sound as they appear, if it is on. */
        val sound: Boolean = false,
        /** A finished set: shown as the big set complete popup instead. */
        val done: RetroAchievements.SetCompletion? = null,
    )

    /** Closes the set complete popup early, if it is showing. */
    private var closeBig: (() -> Unit)? = null

    fun attach() {
        RetroAchievements.addStateListener(accountListener)
        RetroAchievements.addGameListener(this)
    }

    fun detach() {
        RetroAchievements.removeGameListener(this)
        RetroAchievements.removeStateListener(accountListener)
        queue.clear()
        showing?.animate()?.cancel()
        showing?.let(container::removeView)
        showing = null
        closeBig = null
        images.close()
    }

    override fun onGameLoaded(title: String?, total: Int, unlocked: Int, imageUrl: String?, error: String?) {
        val label = context.getString(R.string.ra_title)
        when {
            error == RetroAchievements.ERROR_UNKNOWN_GAME ->
                enqueue(Popup(label, context.getString(R.string.ra_unknown_game), null, 0, null, 5000))
            error != null -> enqueue(Popup(label, context.getString(R.string.ra_game_error, error), null, 0, null, 3500))
            total == 0 -> enqueue(Popup(label, title ?: "", context.getString(R.string.ra_no_achievements), 0, imageUrl, 3500))
            else -> enqueue(Popup(label, title ?: "", context.getString(R.string.ra_game_summary, unlocked, total), 0, imageUrl, 3500))
        }
    }

    override fun onEvent(type: Int, title: String?, description: String?, points: Int, badgeUrl: String?) {
        when (type) {
            RetroAchievements.EVENT_ACHIEVEMENT ->
                enqueue(Popup(context.getString(R.string.ra_unlocked), title ?: "", description, points, badgeUrl, 5000, sound = true))
            // Only when achievements.c has no onSetCompleted to call; otherwise that brings the big popup.
            RetroAchievements.EVENT_GAME_COMPLETED ->
                enqueue(Popup(context.getString(R.string.ra_mastered), title ?: "", null, 0, null, 5000, sound = true))
            RetroAchievements.EVENT_DISCONNECTED ->
                enqueue(Popup(context.getString(R.string.ra_title), context.getString(R.string.ra_disconnected), null, 0, null, 3500))
            RetroAchievements.EVENT_RECONNECTED ->
                enqueue(Popup(context.getString(R.string.ra_title), context.getString(R.string.ra_reconnected), null, 0, null, 2500))
            RetroAchievements.EVENT_SERVER_ERROR ->
                enqueue(Popup(context.getString(R.string.ra_title), description ?: title ?: "", null, 0, null, 3500))
        }
    }

    override fun onSetCompleted(done: RetroAchievements.SetCompletion) {
        enqueue(Popup("", done.gameTitle, null, 0, done.imageUrl, SET_COMPLETE_MILLIS, done = done))
    }

    /** Settings preview: a sample unlock popup, with the unlock sound if it is on. */
    fun previewUnlock() {
        enqueue(Popup(context.getString(R.string.ra_unlocked), context.getString(R.string.popup_preview_title),
            context.getString(R.string.popup_preview_description), 10, "", 5000, sound = true))
    }

    /** Settings preview: a sample set complete popup, with the set complete sound if it is on. */
    fun previewSetComplete() {
        onSetCompleted(RetroAchievements.SetCompletion(false, context.getString(R.string.popup_preview_game), null, "", 48, 805, false))
    }

    /** Any button: the set complete popup goes away early, and the next popup shows. */
    fun closeSetComplete() {
        closeBig?.invoke()
    }

    private fun enqueue(popup: Popup) {
        queue.addLast(popup)
        if (showing == null) showNext()
    }

    private fun showNext() {
        val popup = queue.removeFirstOrNull() ?: return
        scale = AchievementPopupStyle.size(context).scale
        popup.done?.let { showSetComplete(popup, it); return }
        val view = build(popup)
        showing = view
        val area = popupArea()
        val width = minOf(dp(420f), area.width() - dp(32f)).coerceAtLeast(1)
        container.addView(view, FrameLayout.LayoutParams(
            width, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START,
        ).apply { setMargins(area.left + (area.width() - width) / 2, area.top + dp(16f), 0, 0) })
        // With the popup, not the event, so a queued unlock sounds when it is shown.
        if (popup.sound) UnlockSound.playForUnlock(context)

        val duration = if (motion) 220L else 0L
        // A translated view can be clipped by GLSurfaceView's transparent region on Thor.
        // Keep its bounds stable; animate opacity only.
        view.translationY = 0f
        view.alpha = if (motion) 0f else 1f
        // The window only keeps what was opaque at layout time and the game surface sits below it,
        // so a popup that slides in loses its bottom strip unless the region is gathered again.
        view.animate().translationY(0f).alpha(1f).setDuration(duration).setInterpolator(easeOut)
            .setUpdateListener { container.requestTransparentRegion(view) }
            .withEndAction { container.requestTransparentRegion(view) }
            .start()
        view.postDelayed({
            view.animate().alpha(0f).setDuration(duration).withEndAction {
                container.removeView(view)
                container.requestTransparentRegion(container)
                if (showing === view) showing = null
                showNext()
            }.start()
        }, popup.millis)
    }

    /**
     * The set complete popup: the game area dims, gold rays (purple for a subset) turn behind a big
     * card and pixel sparkles burst out. Tap or any button closes it early; otherwise it stays
     * [SET_COMPLETE_MILLIS].
     */
    private fun showSetComplete(popup: Popup, done: RetroAchievements.SetCompletion) {
        val area = popupArea()
        val root = FrameLayout(context).apply {
            isClickable = true
            clipChildren = false
        }
        val accent = if (done.subset) Pixel.PURPLE_LIGHT else Pixel.YELLOW
        val celebration = SetCompleteCelebration(context, accent, motion)
        root.addView(celebration, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val width = minOf(dp(400f), area.width() - Pixel.dp(context, 24f).toInt()).coerceAtLeast(1)
        val card = buildSetCompleteCard(done)
        card.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        // On a short game screen (a DS screen, a small window) the whole card shrinks to fit.
        val room = area.height() - Pixel.dp(context, 16f)
        val fit = if (card.measuredHeight > room) (room / card.measuredHeight).coerceAtLeast(0.4f) else 1f
        card.scaleX = fit
        card.scaleY = fit
        root.addView(card, FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        showing = root
        container.addView(root, FrameLayout.LayoutParams(area.width(), area.height(), Gravity.TOP or Gravity.START)
            .apply { setMargins(area.left, area.top, 0, 0) })
        SetCompleteSound.playForSetComplete(context)

        val duration = if (motion) 260L else 0L
        root.alpha = if (motion) 0f else 1f
        if (motion) {
            card.scaleX = fit * 0.85f
            card.scaleY = fit * 0.85f
            card.animate().scaleX(fit).scaleY(fit).setDuration(320L).setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
        }
        root.animate().alpha(1f).setDuration(duration).setInterpolator(easeOut)
            .setUpdateListener { container.requestTransparentRegion(root) }
            .withEndAction { container.requestTransparentRegion(root) }
            .start()
        var closed = false
        val close = {
            if (!closed) {
                closed = true
                closeBig = null
                root.animate().cancel()
                root.animate().alpha(0f).setDuration(duration).withEndAction {
                    celebration.stop()
                    container.removeView(root)
                    container.requestTransparentRegion(container)
                    if (showing === root) showing = null
                    showNext()
                }.start()
            }
        }
        closeBig = close
        root.setOnClickListener { close() }
        root.postDelayed({ close() }, popup.millis)
    }

    private fun buildSetCompleteCard(done: RetroAchievements.SetCompletion): View {
        val rim = if (done.subset) Pixel.PURPLE_LIGHT else Pixel.YELLOW
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = android.graphics.drawable.LayerDrawable(arrayOf<android.graphics.drawable.Drawable>(
                PixelBoxDrawable(context, Pixel.INK, shadowDp = 0f, borderDp = 3f * scale, border = if (done.subset) Pixel.YELLOW else Pixel.PINK),
                PixelBoxDrawable(context, Pixel.INK, shadowDp = 0f, borderDp = 4f * scale, border = rim),
            )).apply { val inset = dp(6f); setLayerInset(1, inset, inset, inset, inset) }
            setPadding(dp(22f), dp(18f), dp(22f), dp(18f))
        }
        val count = done.achievements
        card.addView(text(
            if (done.subset) context.getString(R.string.ra_set_complete_kicker_subset)
            else context.resources.getQuantityString(R.plurals.ra_set_complete_kicker, count, count),
            display = true, size = 10f, color = if (done.subset) Pixel.YELLOW else Pixel.PINK, spacing = 0.2f,
        ))
        card.addView(text(
            context.getString(when {
                done.subset -> R.string.ra_subset_completed
                done.hardcore -> R.string.ra_set_mastered
                else -> R.string.ra_set_completed
            }),
            display = true, size = 19f, color = if (done.subset) Pixel.ON_INK else Pixel.YELLOW, spacing = 0.15f,
        ), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2f) })

        val iconSize = if (done.subset) 96f else 112f
        val icon = ImageView(context).apply {
            background = android.graphics.drawable.LayerDrawable(arrayOf<android.graphics.drawable.Drawable>(
                PixelBoxDrawable(context, Pixel.INK, shadowDp = 0f, borderDp = 3f * scale, border = if (done.subset) Pixel.PURPLE else Pixel.YELLOW_SOFT),
                PixelBoxDrawable(context, Pixel.PURPLE_DARK, shadowDp = 0f, borderDp = 4f * scale, border = rim),
            )).apply { val inset = dp(5f); setLayerInset(1, inset, inset, inset, inset) }
            val pad = dp(9f)
            setPadding(pad, pad, pad, pad)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        card.addView(icon, LinearLayout.LayoutParams(dp(iconSize + 10f), dp(iconSize + 10f)).apply { topMargin = dp(12f); bottomMargin = dp(10f) })
        done.imageUrl?.let { images.load(icon, it) } ?: icon.setImageResource(R.drawable.retroachievements_mark)

        card.addView(text(done.gameTitle, size = 18f, color = Pixel.ON_INK, weight = 600, lines = 2))
        card.addView(text(
            if (done.subset) "[${done.setTitle.orEmpty()}]" else context.getString(R.string.ra_set_complete_main),
            size = 12f, color = if (done.subset) Pixel.YELLOW else Pixel.ON_INK_SOFT, weight = if (done.subset) 600 else 400, lines = 2,
        ))

        val stats = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val played = playtime()
        val cells = listOf(
            "$count/$count" to context.getString(R.string.ra_set_complete_achievements),
            done.points.toString() to context.getString(R.string.ra_set_complete_points),
            formatPlaytime(played) to context.getString(R.string.ra_set_complete_played),
        )
        cells.forEachIndexed { i, (value, name) ->
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = PixelBoxDrawable(context, Pixel.PURPLE_DARK, shadowDp = 0f, borderDp = 2f * scale, border = Pixel.PURPLE)
                setPadding(dp(4f), dp(7f), dp(4f), dp(7f))
            }
            cell.addView(text(value, display = true, size = 15f, color = Pixel.YELLOW, lines = 1))
            cell.addView(text(name, size = 10.5f, color = Pixel.ON_INK_SOFT, lines = 1))
            stats.addView(cell, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(8f) })
        }
        card.addView(stats, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14f) })

        card.addView(View(context).apply {
            background = PixelBoxDrawable(context, Pixel.MINT, shadowDp = 0f, borderDp = 2f * scale, border = Pixel.ON_INK_SOFT)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(12f)).apply { topMargin = dp(12f); marginStart = dp(4f); marginEnd = dp(4f) })

        val foot = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val who = (RetroAchievements.state as? RetroAchievements.State.LoggedIn)?.displayName
        val date = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date())
        foot.addView(text(listOfNotNull(who, date).joinToString(" · "), size = 11f, color = Pixel.ON_INK_SOFT, lines = 1).apply {
            gravity = Gravity.START
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        foot.addView(text(
            context.getString(if (done.hardcore) R.string.ra_mode_hardcore else R.string.ra_mode_softcore),
            display = true, size = 9f, color = Pixel.INK, spacing = 0.1f, lines = 1,
        ).apply {
            background = PixelBoxDrawable(context, if (done.hardcore) Pixel.CORAL else Pixel.MINT, shadowDp = 0f, borderDp = 0f)
            setPadding(dp(7f), dp(2f), dp(7f), dp(2f))
        })
        card.addView(foot, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8f); marginStart = dp(4f); marginEnd = dp(4f)
        })
        return card
    }

    private fun text(
        value: String, display: Boolean = false, size: Float, color: Int, weight: Int = 400,
        spacing: Float = 0f, lines: Int = 1,
    ) = TextView(context).apply {
        text = value
        typeface = if (display) Fonts.display(context, bold = true) else Fonts.body(context, weight)
        textSize = size * scale
        letterSpacing = spacing
        setTextColor(color)
        gravity = Gravity.CENTER_HORIZONTAL
        maxLines = lines
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    /** "14h 32m", "45m", or "<1m". */
    private fun formatPlaytime(millis: Long): String {
        val minutes = millis / 60_000
        return when {
            minutes < 1 -> "<1m"
            minutes < 60 -> "${minutes}m"
            else -> "${minutes / 60}h ${minutes % 60}m"
        }
    }

    /** The game screen's bounds in [container], below any display cutout at its top edge. */
    private fun popupArea(): Rect {
        val fallbackWidth = container.width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
        val fallbackHeight = container.height.takeIf { it > 0 } ?: context.resources.displayMetrics.heightPixels
        val area = gameArea()?.takeIf { it.width() > 0 && it.height() > 0 }
            ?: Rect(0, 0, fallbackWidth, fallbackHeight)
        val cutout = container.rootWindowInsets?.displayCutout?.safeInsetTop ?: 0
        return Rect(area).apply { top = maxOf(top, cutout) }
    }

    private fun build(popup: Popup): View {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val alpha = AchievementPopupStyle.alpha(AchievementPopupStyle.opacity(context))
            val fill = (Pixel.INK and 0x00FFFFFF) or (alpha shl 24)
            val box = PixelBoxDrawable(context, fill, shadowDp = 4f * scale, borderDp = 3f * scale, border = Pixel.YELLOW)
            background = box
            setPadding(dp(12f), dp(10f), dp(16f) + box.shadow.toInt(), dp(10f) + box.shadow.toInt())
            isBaselineAligned = false
            elevation = 0f
        }
        if (popup.imageUrl != null) {
            val badge = ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(56f), dp(56f)).apply { marginEnd = dp(12f) }
                background = PixelBoxDrawable(context, Pixel.PURPLE_DARK, shadowDp = 0f, borderDp = 2f * scale, border = Pixel.ON_INK_SOFT)
                setPadding(dp(2f), dp(2f), dp(2f), dp(2f))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            panel.addView(badge)
            // A local RA mark stays visible while a bounded, cached image request runs.
            images.load(badge, popup.imageUrl)
        }
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(TextView(context).apply {
            text = popup.label.uppercase()
            typeface = Fonts.display(context, bold = true)
            textSize = 11f * scale
            letterSpacing = 0.1f
            setTextColor(Pixel.YELLOW)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = true
        })
        column.addView(TextView(context).apply {
            text = popup.title
            typeface = Fonts.body(context, 600)
            textSize = 15f * scale
            setTextColor(Pixel.ON_INK)
            maxWidth = dp(420f)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = true
        })
        if (!popup.detail.isNullOrBlank()) {
            column.addView(TextView(context).apply {
                text = popup.detail
                typeface = Fonts.body(context)
                textSize = 12f * scale
                setTextColor(Pixel.ON_INK_SOFT)
                maxWidth = dp(420f)
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
                includeFontPadding = true
            })
        }
        panel.addView(column, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (popup.points > 0) {
            panel.addView(TextView(context).apply {
                text = context.resources.getQuantityString(R.plurals.ra_points, popup.points, popup.points)
                typeface = Fonts.display(context, bold = true)
                textSize = 11f * scale
                setTextColor(Pixel.INK)
                background = PixelBoxDrawable(context, Pixel.YELLOW, shadowDp = 0f, borderDp = 0f)
                setPadding(dp(8f), dp(3f), dp(8f), dp(3f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = dp(14f) }
            })
        }
        return panel
    }

    private fun dp(v: Float) = Pixel.dp(context, v * scale).toInt()

    private companion object {
        const val SET_COMPLETE_MILLIS = 8000L
    }
}
