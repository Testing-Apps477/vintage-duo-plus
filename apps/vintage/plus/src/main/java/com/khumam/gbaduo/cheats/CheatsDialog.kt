package com.khumam.gbaduo.cheats

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.khumam.gbaduo.library.ui.Fonts
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.library.ui.PixelBoxDrawable
import com.khumam.gbaduo.player.PixelMenuDialog

/**
 * The quick menu's Cheats screen, in the same look as [PixelMenuDialog]. Loads RetroArch .cht
 * files into this game's list; each cheat can be turned on or off, starred (favourites stay
 * at the top), moved within its group, or removed from the list.
 *
 * Cheats can also be typed in by hand ([CheatEditDialog]), and changed later. When the list
 * already has cheats, a loaded or downloaded file can be added to it or can replace it.
 *
 * Cheats can also come straight from RetroArch's cheat database ([RetroArchCheats]), limited to
 * this game's platform: the files that look like this game come first, the rest by letter.
 *
 * Controller: A on/off, Y favourite, L / R move up / down, X more (also for removing).
 * Touch: tap on/off, hold for more. B or Back closes.
 */
class CheatsDialog(
    context: Context,
    private val store: CheatStore,
    private val session: CheatSession,
    /** Opens the system file picker; calls back on the main thread with the file's text, or null. */
    private val pickFile: ((String?) -> Unit) -> Unit,
    private val onDone: () -> Unit,
    /** RetroArch's cheat files for this game's platform; null leaves the download out. */
    private val retroArch: RetroArchCheats? = null,
    /** This game's names to find its files by: the ROM's file name and its header title. */
    private val gameNames: List<String> = emptyList(),
) : Dialog(context) {

    private var list = store.load()
    private lateinit var rows: LinearLayout
    private lateinit var scroll: ScrollView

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
        setOnDismissListener { session.onApplied = null; onDone() }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = PixelBoxDrawable(context, Pixel.INK, shadowDp = 5f, borderDp = 3f, border = Pixel.PURPLE_LIGHT, shadowColor = SHADOW)
            val edge = dp(16f)
            setPadding(edge, edge - dp(2f), edge + dp(5f), edge + dp(5f))
        }
        panel.addView(TextView(context).apply {
            text = "CHEATS"
            typeface = Fonts.display(context, bold = true)
            textSize = 15f
            letterSpacing = 0.08f
            setTextColor(Pixel.YELLOW)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4f) })
        panel.addView(TextView(context).apply {
            text = "A on/off · Y favourite · L/R move · X more\nTap on/off · hold for more"
            typeface = Fonts.body(context, 500)
            textSize = 11f
            setTextColor(Pixel.ON_INK_SOFT)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6f) })

        rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = true; addView(rows) }
        panel.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val screen = context.resources.displayMetrics
        val width = minOf(dp(460f), (screen.widthPixels * 0.92f).toInt())
        setContentView(panel, ViewGroup.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT))
        window?.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
        // Taller than ~85% of the screen scrolls.
        val maxHeight = (screen.heightPixels * 0.85f).toInt() - dp(110f)
        scroll.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            if (bottom - top > maxHeight) scroll.layoutParams = scroll.layoutParams.apply { height = maxHeight }
        }

        // The core tells which codes it couldn't read once it has them.
        session.onApplied = { scroll.post { if (isShowing) render(focusedCheatId()) } }
        render(null)
    }

    /** Rebuilds the rows, keeping the cursor on [focusId] (a cheat id), or on the first row. */
    private fun render(focusId: Long?, focusAction: Int = -1) {
        rows.removeAllViews()
        var focus: View? = null
        val actions = buildList<Pair<String, () -> Unit>> {
            add("Add cheat by hand…" to ::addManual)
            add("Load .cht file…" to ::loadFile)
            if (retroArch != null) add("Download from RetroArch…" to ::downloadFromRetroArch)
            if (list.cheats.any { it.enabled }) add("Turn all off" to { change(list.allOff(), null) })
            if (!list.isEmpty) add("Remove all…" to ::confirmRemoveAll)
        }
        actions.forEachIndexed { i, (label, action) ->
            val row = row(label, Pixel.PURPLE_DARK).apply { setOnClickListener { action() } }
            if (i == focusAction || (focus == null && i == 0)) focus = row
            rows.addView(row, rowParams())
        }
        if (list.isEmpty) {
            rows.addView(TextView(context).apply {
                text = "No cheats yet. Type one in, or load a RetroArch .cht file made for this game: its cheats appear here."
                typeface = Fonts.body(context, 500)
                textSize = 13f
                setTextColor(Pixel.ON_INK_SOFT)
                setPadding(dp(4f), dp(10f), dp(4f), dp(4f))
            })
        }
        val rejected = session.rejected
        var dividerAdded = false
        for (cheat in list.cheats) {
            if (!cheat.favorite && !dividerAdded && list.cheats.first().favorite) {
                dividerAdded = true
                rows.addView(View(context).apply { setBackgroundColor(Pixel.PURPLE) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2f)).apply { topMargin = dp(8f) })
            }
            val row = row(label(cheat, cheat.id in rejected), if (cheat.enabled) ON_FILL else Pixel.PURPLE_DARK, if (cheat.enabled) Pixel.MINT else Pixel.YELLOW).apply {
                tag = cheat.id
                setOnClickListener { change(list.toggle(cheat.id), cheat.id) }
                setOnLongClickListener { showActions(cheat.id); true }
            }
            if (cheat.id == focusId) focus = row
            rows.addView(row, rowParams())
        }
        focus?.let { f -> f.post { f.requestFocusFromTouch(); f.requestRectangleOnScreen(android.graphics.Rect(0, 0, f.width, f.height)) } }
    }

    private fun label(cheat: Cheat, rejected: Boolean): String {
        val state = if (cheat.enabled) "ON " else "OFF"
        val star = if (cheat.favorite) "★ " else ""
        val warning = if (rejected && cheat.enabled) "\n⚠ This code wasn't recognised" else ""
        return "$state  $star${cheat.description}$warning"
    }

    private fun rowParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) }

    /** [focused] is the face under the cursor: a cheat that is on stays green there. */
    private fun row(label: String, fill: Int, focused: Int = Pixel.YELLOW): TextView {
        val box = PixelBoxDrawable(context, fill, shadowDp = 0f, borderDp = 2f, border = Pixel.PURPLE,
            focusedFill = focused, focusedBorder = Pixel.PINK)
        return TextView(context).apply {
            text = label
            typeface = Fonts.body(context, 600)
            textSize = 14f
            setTextColor(Pixel.ON_INK)
            gravity = Gravity.CENTER_VERTICAL
            background = box
            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
            isClickable = true
            isFocusable = true
            setOnFocusChangeListener { v, has -> (v as TextView).setTextColor(if (has) Pixel.INK else Pixel.ON_INK) }
        }
    }

    private fun focusedCheatId(): Long? = currentFocus?.tag as? Long

    /** Saves [next], hands its cheats to the core and redraws with the cursor on [focusId]. */
    private fun change(next: CheatList, focusId: Long?, focusAction: Int = 0, codesChanged: Boolean = false) {
        val enabledChanged = codesChanged || next.active() != list.active()
        list = next
        runCatching { store.save(next) }
        if (enabledChanged) session.request(next.active())
        render(focusId, if (focusId == null) focusAction else -1)
    }

    private fun showActions(id: Long) {
        val cheat = list[id] ?: return
        val items = listOf<Pair<String, () -> Unit>>(
            (if (cheat.enabled) "Turn off" else "Turn on") to { change(list.toggle(id), id) },
            (if (cheat.favorite) "Remove from favourites" else "Add to favourites") to { change(list.toggleFavorite(id), id) },
            "Edit name and code…" to { editCheat(id) },
            "Move up" to { change(list.move(id, -1), id) },
            "Move down" to { change(list.move(id, +1), id) },
            "Remove from list" to { remove(id) },
        )
        PixelMenuDialog(context, cheat.description, items).show()
    }

    private fun remove(id: Long) {
        val index = list.cheats.indexOfFirst { it.id == id }
        val next = list.remove(id)
        // The cursor goes to the cheat that took its place, or the one above at the end.
        val neighbour = next.cheats.getOrNull(index)?.id ?: next.cheats.getOrNull(index - 1)?.id
        change(next, neighbour)
    }

    private fun confirmRemoveAll() {
        PixelMenuDialog(context, "Remove all ${list.cheats.size} cheats?", listOf(
            "Keep them" to {},
            "Remove all" to { change(list.clear(), null) },
        )).show()
    }

    private fun addManual() {
        CheatEditDialog(context, "Add cheat") { name, code ->
            val (next, id) = list.addManual(name, code)
            if (id == null) {
                toast("That cheat is already in the list.", short = true)
                false
            } else {
                change(next, id)
                true
            }
        }.show()
    }

    private fun editCheat(id: Long) {
        val cheat = list[id] ?: return
        CheatEditDialog(context, "Edit cheat", cheat.description, cheat.code) { name, code ->
            // A cheat that is on gets its new code at once.
            change(list.edit(id, name, code), id, codesChanged = cheat.enabled && code != cheat.code)
            true
        }.show()
    }

    private fun loadFile() {
        pickFile load@{ text ->
            if (text == null) return@load
            addFromText(text)
        }
    }

    /**
     * A .cht file's cheats: straight into an empty list; otherwise the player picks adding them
     * to the list or replacing it.
     */
    private fun addFromText(text: String) {
        val parsed = ChtFile.parse(text)
        if (parsed.isEmpty) {
            toast("That file has no cheats in RetroArch's .cht format.")
            return
        }
        if (list.isEmpty || parsed.entries.isEmpty()) {
            takeCheats(parsed, replace = false)
            return
        }
        val count = parsed.entries.size
        val have = list.cheats.size
        PixelMenuDialog(context, if (count == 1) "Load 1 cheat" else "Load $count cheats", listOf(
            "Add to the list (keep my $have)" to { takeCheats(parsed, replace = false) },
            "Replace the list (remove my $have)" to { takeCheats(parsed, replace = true) },
            "Cancel" to {},
        )).show()
    }

    /** Adds [parsed] to the list, or puts it in place of the list, and says how many. */
    private fun takeCheats(parsed: ChtFile.Result, replace: Boolean) {
        val (next, added) = if (replace) list.replaceAll(parsed.entries) else list.addAll(parsed.entries)
        val focusId = next.cheats.firstOrNull { it.id !in list.cheats.map(Cheat::id) }?.id
        change(next, focusId)
        val parts = buildList {
            add(when {
                replace -> if (added == 1) "Replaced the list with 1 cheat" else "Replaced the list with $added cheats"
                added == 1 -> "Added 1 cheat"
                else -> "Added $added cheats"
            })
            val duplicates = parsed.entries.size - added
            if (duplicates > 0) add(if (replace) "$duplicates repeats left out" else "$duplicates already in the list")
            if (parsed.skipped > 0) add("${parsed.skipped} skipped: RetroArch memory-search cheats aren't supported")
        }
        toast(parts.joinToString(". ") + ".")
    }

    /** Busy with the database; a second press waits for the first. */
    private var downloading = false

    private fun downloadFromRetroArch() {
        val db = retroArch ?: return
        if (downloading) return
        downloading = true
        toast("Looking up RetroArch's ${db.platformLabel} cheats…", short = true)
        background({ db.list() }) { files, error ->
            downloading = false
            if (files == null) {
                toast("Couldn't reach RetroArch's cheat database. Check the internet connection and try again." +
                    (error?.message?.let { " ($it)" } ?: ""))
                return@background
            }
            if (files.isEmpty()) { toast("RetroArch has no ${db.platformLabel} cheats."); return@background }
            showMatches(files)
        }
    }

    /** The files that look like this game, then a way to every other file of the platform. */
    private fun showMatches(files: List<String>) {
        val platform = retroArch?.platformLabel ?: return
        val matches = RetroArchCheatMatch.best(files, gameNames)
        val items = buildList<Pair<String, () -> Unit>> {
            matches.forEach { name -> add(RetroArchCheatMatch.label(name) to { downloadFile(name) }) }
            add("Browse all ${files.size} $platform cheat files…" to { showLetters(files) })
        }
        val title = if (matches.isEmpty()) "No match for this game" else "RetroArch cheats for this game"
        PixelMenuDialog(context, title, items).show()
    }

    private fun showLetters(files: List<String>) {
        val byLetter = files.groupBy(RetroArchCheatMatch::letter).toSortedMap()
        val items = byLetter.map { (letter, names) -> "$letter  (${names.size})" to { showFiles(letter, names) } }
        PixelMenuDialog(context, "Browse by letter", items).show()
    }

    private fun showFiles(letter: Char, names: List<String>) {
        val items = names.map { name -> RetroArchCheatMatch.label(name) to { downloadFile(name) } }
        PixelMenuDialog(context, "Games: $letter", items).show()
    }

    private fun downloadFile(name: String) {
        val db = retroArch ?: return
        if (downloading) return
        downloading = true
        toast("Downloading ${RetroArchCheatMatch.label(name)}…", short = true)
        background({ db.download(name) }) { text, error ->
            downloading = false
            if (text == null) {
                toast("That cheat file couldn't be downloaded." + (error?.message?.let { " ($it)" } ?: ""))
                return@background
            }
            addFromText(text)
        }
    }

    /** Runs [work] on a worker thread, then [done] on the main thread while this screen is still open. */
    private fun <T> background(work: () -> T, done: (T?, Throwable?) -> Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread {
            val result = runCatching(work)
            main.post {
                if (isShowing) {
                    done(result.getOrNull(), result.exceptionOrNull())
                } else {
                    downloading = false
                }
            }
        }.start()
    }

    private fun toast(text: String, short: Boolean = false) = Toast.makeText(context, text, if (short) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val id = focusedCheatId()
            when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> { if (event.repeatCount == 0) currentFocus?.performClick(); return true }
                KeyEvent.KEYCODE_BUTTON_B -> { if (event.repeatCount == 0) cancel(); return true }
                KeyEvent.KEYCODE_BUTTON_Y -> { if (id != null && event.repeatCount == 0) change(list.toggleFavorite(id), id); return true }
                KeyEvent.KEYCODE_BUTTON_X -> { if (id != null && event.repeatCount == 0) showActions(id); return true }
                KeyEvent.KEYCODE_BUTTON_L1 -> { if (id != null) change(list.move(id, -1), id); return true }
                KeyEvent.KEYCODE_BUTTON_R1 -> { if (id != null) change(list.move(id, +1), id); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private companion object {
        const val SHADOW = 0x99000000.toInt()
        /** A cheat that is on: a greener face than the off rows. */
        const val ON_FILL = 0xFF2E5A4C.toInt()
    }
}
