package com.khumam.gbaduo.achievements

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.khumam.gbaduo.R
import com.khumam.gbaduo.library.ui.Fonts
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.library.ui.PixelBoxDrawable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Quick menu > RetroAchievements: the quick menu's own look (ink panel, purple outline, Silkscreen
 * headings, rows that light up yellow under the D-pad cursor), one page per set. The main set comes
 * first, then each subset; L / R or a tap on a tab switches pages. A row's A or tap shows its full text.
 */
class AchievementListDialog(
    context: Context,
    private val data: AchievementSets?,
    /** Shown when there is nothing to list (no achievements for this ROM, or not loaded yet). */
    private val emptyText: String,
) : Dialog(context) {

    private val images = AchievementImages(java.io.File(context.cacheDir, "ra-badges"))
    private var page = 0
    private lateinit var headerIcon: ImageView
    private lateinit var headerTitle: TextView
    private lateinit var headerBar: ProgressBarView
    private lateinit var headerStats: TextView
    private val tabs = mutableListOf<TextView>()
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private val dateFormat = SimpleDateFormat("MMM d", Locale.getDefault())

    private fun dp(v: Float) = Pixel.dp(context, v).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.3f)
            setGravity(Gravity.CENTER)
            setWindowAnimations(0)
        }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = PixelBoxDrawable(context, Pixel.INK, shadowDp = 5f, borderDp = 3f, border = Pixel.PURPLE_LIGHT, shadowColor = SHADOW)
            val edge = dp(14f)
            setPadding(edge, edge - dp(2f), edge + Pixel.dp(context, 5f).toInt(), edge + Pixel.dp(context, 5f).toInt())
        }

        // Header: picture, "RETROACHIEVEMENTS", the page's name, progress bar and totals.
        val header = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        headerIcon = ImageView(context).apply {
            background = PixelBoxDrawable(context, Pixel.PURPLE_DARK, shadowDp = 0f, borderDp = 2f, border = Pixel.YELLOW)
            setPadding(dp(2f), dp(2f), dp(2f), dp(2f))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        header.addView(headerIcon, LinearLayout.LayoutParams(dp(56f), dp(56f)).apply { marginEnd = dp(12f) })
        val headerText = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        headerText.addView(label(context.getString(R.string.ra_title).uppercase(), 13f, Pixel.YELLOW))
        headerTitle = TextView(context).apply {
            typeface = Fonts.body(context, 600)
            textSize = 15f
            setTextColor(Pixel.ON_INK)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        headerText.addView(headerTitle)
        val statsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        headerBar = ProgressBarView(context)
        statsRow.addView(headerBar, LinearLayout.LayoutParams(0, dp(10f), 1f).apply { marginEnd = dp(8f) })
        headerStats = TextView(context).apply {
            typeface = Fonts.body(context)
            textSize = 12f
            setTextColor(Pixel.ON_INK_SOFT)
        }
        statsRow.addView(headerStats)
        headerText.addView(statsRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3f) })
        header.addView(headerText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(header)

        // Tabs, only when there is more than one set.
        val sets = data?.sets.orEmpty()
        if (sets.size > 1) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(label("L", 10f, Pixel.ON_INK_SOFT), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6f) })
            sets.forEachIndexed { index, set ->
                val tab = TextView(context).apply {
                    gravity = Gravity.CENTER
                    typeface = Fonts.body(context, 600)
                    textSize = 12f
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(6f), dp(5f), dp(6f), dp(5f))
                    setOnClickListener { showPage(index) }
                }
                tabs += tab
                row.addView(tab, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (index > 0) marginStart = dp(6f) })
            }
            row.addView(label("R", 10f, Pixel.ON_INK_SOFT), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
            panel.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12f) })
        }

        list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(list) }
        panel.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })

        val hints = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        if (sets.size > 1) hints.addView(label(context.getString(R.string.ra_list_hint_sets), 9f, Pixel.ON_INK_SOFT))
        hints.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        hints.addView(label(context.getString(R.string.ra_list_hint_rows), 9f, Pixel.ON_INK_SOFT))
        panel.addView(hints, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) })

        val screen = context.resources.displayMetrics
        val width = minOf(dp(560f), (screen.widthPixels * 0.94f).toInt())
        setContentView(panel, ViewGroup.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT))
        window?.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
        // Long lists scroll inside ~85% of the screen's height.
        scroll.post {
            val max = (screen.heightPixels * 0.85f).toInt() - (panel.height - scroll.height)
            if (scroll.height > max) scroll.layoutParams = scroll.layoutParams.apply { height = max.coerceAtLeast(dp(120f)) }
        }
        showPage(0)
    }

    override fun dismiss() {
        images.close()
        super.dismiss()
    }

    private fun showPage(index: Int) {
        val sets = data?.sets.orEmpty()
        page = index.coerceIn(0, (sets.size - 1).coerceAtLeast(0))
        val set = sets.getOrNull(page)
        val main = page == 0
        // The main set's picture is the game's; a subset uses its own, or the game's if it has none.
        val picture = if (main) data?.gameImage else set?.badge ?: data?.gameImage
        headerIcon.setImageDrawable(null)
        picture?.let { images.load(headerIcon, it) }
        headerTitle.text = when {
            data == null -> ""
            main || set == null -> data.gameTitle
            else -> set.title
        }
        if (set != null) {
            headerBar.fraction = if (set.total > 0) set.unlocked.toFloat() / set.total else 0f
            headerBar.visibility = View.VISIBLE
            val totals = context.getString(R.string.ra_list_totals, set.unlocked, set.total, set.pointsUnlocked, set.points)
            headerStats.text = if (set.complete) "$totals · " + context.getString(R.string.ra_list_completed) else totals
            headerStats.setTextColor(if (set.complete) Pixel.MINT else Pixel.ON_INK_SOFT)
        } else {
            headerBar.visibility = View.GONE
            headerStats.text = ""
        }
        tabs.forEachIndexed { i, tab ->
            val s = sets[i]
            val name = if (i == 0) context.getString(R.string.ra_list_main_set) else context.getString(R.string.ra_list_subset)
            val mark = if (s.complete) " ✓" else ""
            val title = if (i == 0) "${s.unlocked} / ${s.total}" else "${s.title} ${s.unlocked}/${s.total}"
            val on = i == page
            tab.text = android.text.SpannableStringBuilder().apply {
                append(name.uppercase() + mark)
                setSpan(android.text.style.AbsoluteSizeSpan(dp(10f)), 0, length, 0)
                setSpan(CustomTypefaceSpan(Fonts.display(context, bold = true)), 0, length, 0)
                if (s.complete && !on) setSpan(android.text.style.ForegroundColorSpan(Pixel.MINT), 0, length, 0)
                append("\n")
                append(title)
            }
            tab.setTextColor(if (on) Pixel.INK else Pixel.ON_INK_SOFT)
            tab.background = PixelBoxDrawable(context, if (on) Pixel.YELLOW else Pixel.PURPLE_DARK, shadowDp = 0f, borderDp = 2f,
                border = if (on) Pixel.PINK else Pixel.PURPLE)
        }
        fillList(set)
    }

    private fun fillList(set: AchievementSets.Set?) {
        list.removeAllViews()
        scroll.scrollTo(0, 0)
        if (set == null || set.achievements.isEmpty()) {
            list.addView(TextView(context).apply {
                text = emptyText
                typeface = Fonts.body(context)
                textSize = 14f
                setTextColor(Pixel.ON_INK_SOFT)
                setPadding(0, dp(8f), 0, dp(8f))
            })
            return
        }
        var first: View? = null
        fun section(title: Int, items: List<AchievementSets.Achievement>) {
            if (items.isEmpty()) return
            list.addView(label(context.getString(title).uppercase(), 10f, Pixel.ON_INK_SOFT),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = if (list.childCount == 0) 0 else dp(10f); bottomMargin = dp(2f)
                })
            items.forEach { a ->
                val row = row(a)
                if (first == null) first = row
                list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
            }
        }
        section(R.string.ra_list_tracking, set.tracking)
        section(R.string.ra_list_almost, set.almostThere)
        section(R.string.ra_list_locked, set.locked)
        section(R.string.ra_list_unlocked, set.earned)
        first?.post { first?.requestFocusFromTouch() }
    }

    private fun row(a: AchievementSets.Achievement): View {
        val texts = mutableListOf<TextView>()
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = PixelBoxDrawable(context, Pixel.PURPLE_DARK, shadowDp = 0f, borderDp = 2f, border = Pixel.PURPLE,
                focusedFill = Pixel.YELLOW, focusedBorder = Pixel.PINK)
            setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
            isClickable = true
            isFocusable = true
        }
        val badge = ImageView(context).apply {
            background = PixelBoxDrawable(context, Pixel.PURPLE_DARK, shadowDp = 0f, borderDp = 2f, border = Pixel.ON_INK_SOFT)
            setPadding(dp(2f), dp(2f), dp(2f), dp(2f))
            scaleType = ImageView.ScaleType.FIT_CENTER
            if (!a.unlocked) colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            imageAlpha = if (a.unlocked) 255 else 160
        }
        row.addView(badge, LinearLayout.LayoutParams(dp(40f), dp(40f)).apply { marginEnd = dp(10f) })
        a.badge?.let { images.load(badge, it) }

        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val name = TextView(context).apply {
            text = a.title
            typeface = Fonts.body(context, 600)
            textSize = 13.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            tag = if (a.unlocked) Pixel.ON_INK else Pixel.ON_INK_SOFT
        }
        val description = TextView(context).apply {
            text = a.description
            typeface = Fonts.body(context)
            textSize = 11.5f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            tag = Pixel.ON_INK_SOFT
        }
        column.addView(name)
        column.addView(description)
        texts += name
        texts += description
        if (!a.unlocked && a.progress.isNotBlank()) {
            val progress = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val bar = ProgressBarView(context).apply { fraction = (a.percent / 100f).coerceIn(0f, 1f) }
            progress.addView(bar, LinearLayout.LayoutParams(dp(110f), dp(8f)).apply { marginEnd = dp(6f) })
            val value = TextView(context).apply {
                text = a.progress
                typeface = Fonts.body(context, 500)
                textSize = 11f
                tag = Pixel.YELLOW
            }
            progress.addView(value)
            texts += value
            column.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3f) })
        }
        row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        if (a.unlocked && a.unlockTime > 0) {
            val date = label("✓ " + dateFormat.format(Date(a.unlockTime * 1000)).uppercase(), 9f, Pixel.MINT)
            date.tag = Pixel.MINT
            texts += date
            row.addView(date, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f) })
        }
        val points = TextView(context).apply {
            text = a.points.toString()
            typeface = Fonts.display(context, bold = true)
            textSize = 10f
            setPadding(dp(6f), dp(3f), dp(6f), dp(3f))
        }
        fun paintPoints(focused: Boolean) {
            val (fill, ink) = when {
                focused -> Pixel.INK to Pixel.YELLOW
                a.unlocked -> Pixel.YELLOW to Pixel.INK
                else -> Pixel.PURPLE to Pixel.ON_INK
            }
            points.background = PixelBoxDrawable(context, fill, shadowDp = 0f, borderDp = 0f)
            points.setTextColor(ink)
        }
        row.addView(points, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f) })

        fun paint(focused: Boolean) {
            texts.forEach { it.setTextColor(if (focused) Pixel.INK else it.tag as Int) }
            paintPoints(focused)
        }
        paint(false)
        row.setOnFocusChangeListener { _, focused -> paint(focused) }
        // A or a tap: show the full name and description, or cut them short again.
        row.setOnClickListener {
            val open = description.maxLines == 2
            name.maxLines = if (open) Int.MAX_VALUE else 1
            description.maxLines = if (open) Int.MAX_VALUE else 2
        }
        return row
    }

    private fun label(text: String, size: Float, color: Int) = TextView(context).apply {
        this.text = text
        typeface = Fonts.display(context, bold = true)
        textSize = size
        letterSpacing = 0.08f
        setTextColor(color)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val count = data?.sets?.size ?: 0
            when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> { currentFocus?.performClick(); return true }
                KeyEvent.KEYCODE_BUTTON_B -> { cancel(); return true }
                KeyEvent.KEYCODE_BUTTON_L1 -> { if (count > 1) showPage((page - 1 + count) % count); return true }
                KeyEvent.KEYCODE_BUTTON_R1 -> { if (count > 1) showPage((page + 1) % count); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** A flat bar: mint fill on dark purple, inside a soft outline. */
    class ProgressBarView(context: Context) : View(context) {
        var fraction = 0f
            set(value) { field = value.coerceIn(0f, 1f); invalidate() }
        private val paint = Paint()
        private val line = Pixel.dp(context, 2f)

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            paint.color = Pixel.ON_INK_SOFT
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.color = Pixel.PURPLE_DARK
            canvas.drawRect(line, line, w - line, h - line, paint)
            paint.color = Pixel.MINT
            canvas.drawRect(line, line, line + (w - 2 * line) * fraction, h - line, paint)
        }
    }

    private class CustomTypefaceSpan(private val face: android.graphics.Typeface) : android.text.style.MetricAffectingSpan() {
        override fun updateDrawState(tp: android.text.TextPaint) { tp.typeface = face }
        override fun updateMeasureState(tp: android.text.TextPaint) { tp.typeface = face }
    }

    private companion object {
        const val SHADOW = 0x99000000.toInt()
    }
}
