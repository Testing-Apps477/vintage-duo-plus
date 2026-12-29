package desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.khumam.gbaduo.achievements.AchievementSets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The quick menu's RetroAchievements page: the main set, or one of the subsets after it. Left and right go from one set to
 * the next; picking a row shows its whole text, or cuts it short again.
 */
class AchievementPage private constructor(
    val data: AchievementSets?,
    val index: Int,
    /** Said when there is nothing to list. */
    val emptyText: String,
    /** The set's achievements in the order they are listed, under their headings. */
    val sections: List<Pair<String, List<AchievementSets.Achievement>>>,
    /** The rows showing their whole text. */
    val opened: SnapshotStateMap<Int, Boolean>,
    private val show: (Int) -> Unit,
    back: () -> Unit,
    /** Saves what the achievements check as a file; null when there is nothing to save. */
    val export: (() -> Unit)?,
) : MenuPage("RetroAchievements", List(sections.sumOf { it.second.size }) { row -> "" to { opened[row] = opened[row] != true } }, back = back, clear = export?.let { { _ -> it() } }) {
    val set get() = data?.sets?.getOrNull(index)

    /** The row the mouse went to: the list doesn't move under it. */
    var pointed = -1

    fun showSet(next: Int) { if (next != index) show(next) }

    /** Where a row is in the list, which has the headings too: what to show with it (its heading, for the first below one), and itself. */
    fun place(row: Int): Pair<Int, Int> {
        var first = 0
        sections.forEachIndexed { i, (_, list) ->
            if (row < first + list.size) return (row + i + if (row == first) 0 else 1) to row + i + 1
            first += list.size
        }
        return 0 to 0
    }

    override fun side(by: Int) {
        val count = data?.sets?.size ?: 0
        if (count > 1) show((index + by).mod(count))
    }

    override fun onPad(new: Int) = when {
        new and Pad.LEFT_BUTTON != 0 -> side(-1)
        new and Pad.RIGHT_BUTTON != 0 -> side(1)
        else -> super.onPad(new)
    }

    companion object {
        fun of(data: AchievementSets?, emptyText: String, open: (MenuPage) -> Unit, back: () -> Unit, index: Int = 0, export: (() -> Unit)? = null): AchievementPage {
            val set = data?.sets?.getOrNull(index)
            val sections = listOf("Almost there" to set?.almostThere, "Locked" to set?.locked, "Unlocked" to set?.earned)
                .mapNotNull { (name, list) -> list?.takeIf { it.isNotEmpty() }?.let { name to it } }
            return AchievementPage(data, index, emptyText, sections, mutableStateMapOf(), { open(of(data, emptyText, open, back, it, export)) }, back, export.takeIf { sections.isNotEmpty() })
        }
    }
}

/** As the phone app's AchievementListDialog.kt draws it. */
@Composable
fun AchievementList(page: AchievementPage, onOutside: () -> Unit) {
    val theme = Look.theme
    val sets = page.data?.sets.orEmpty()
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0x4D000000)).clickable(remember { MutableInteractionSource() }, null, onClick = onOutside), Alignment.Center) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(0.94f).heightIn(max = maxHeight * 0.9f).pointerInput(Unit) { detectTapGestures { } }
            .pixelBox(Color(theme.ink), Color(theme.purpleLight), 3.dp, 5.dp, Color(0x99000000)).padding(start = 14.dp, top = 12.dp, end = 19.dp, bottom = 19.dp)) {
            Header(page)
            if (sets.size > 1) Row(Modifier.padding(top = 12.dp).height(IntrinsicSize.Max), Arrangement.spacedBy(6.dp)) {
                sets.forEachIndexed { i, set -> Tab(set, main = i == 0, on = i == page.index, Modifier.weight(1f).fillMaxHeight()) { page.showSet(i) } }
            }
            Rows(page, Modifier.weight(1f, fill = false).padding(top = 8.dp))
            Row(Modifier.padding(top = 10.dp).fillMaxWidth(), Arrangement.SpaceBetween) {
                Hint(if (sets.size > 1) "Left / Right: set" else "")
                page.export?.let { Hint(if (LastUsed.now == LastUsed.CONTROLLER) "${Pad.short(Pad.X)}: export rules" else "Delete: export rules", Modifier.clickable(onClick = it)) }
                Hint(if (page.rows.isEmpty()) "B: close" else "A: more   B: close")
            }
        }
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) = Label(text.uppercase(), modifier, size = 9.sp, display = true, bold = true, color = Look.theme.onInkSoft, maxLines = 1, spacing = 0.08.em)

/** The set's picture, name, bar and totals. */
@Composable
private fun Header(page: AchievementPage) {
    val theme = Look.theme
    val set = page.set
    Row(verticalAlignment = Alignment.CenterVertically) {
        // A subset without a picture of its own has the game's.
        val picture = rememberBadge(set?.badge?.takeIf { page.index > 0 } ?: page.data?.gameImage)
        Box(Modifier.size(56.dp).pixelBox(Color(theme.purpleDark), Color(theme.yellow), 2.dp).padding(2.dp)) {
            picture?.let { Image(it, null, Modifier.fillMaxSize()) }
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Label("RETROACHIEVEMENTS", size = 13.sp, display = true, bold = true, color = theme.yellow, maxLines = 1, spacing = 0.08.em)
            (if (page.index == 0) page.data?.gameTitle else set?.title)?.let { Label(it, size = 15.sp, bold = true, color = theme.onInk, maxLines = 1) }
            if (set != null) Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Bar(if (set.total > 0) set.unlocked.toFloat() / set.total else 0f, Modifier.weight(1f).height(10.dp))
                Label("${set.unlocked} / ${set.total} · ${set.pointsUnlocked} / ${set.points} pts" + if (set.complete) " · COMPLETED" else "", Modifier.padding(start = 8.dp),
                    size = 12.sp, color = if (set.complete) theme.mint else theme.onInkSoft, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Bar(part: Float, modifier: Modifier) = Box(modifier.pixelBox(Color(Look.theme.purpleDark), Color(Look.theme.onInkSoft), 2.dp).padding(2.dp)) {
    Box(Modifier.fillMaxHeight().fillMaxWidth(part.coerceIn(0f, 1f)).background(Color(Look.theme.mint)))
}

@Composable
private fun Tab(set: AchievementSets.Set, main: Boolean, on: Boolean, modifier: Modifier, pick: () -> Unit) {
    val theme = Look.theme
    Column(modifier.clickable(remember { MutableInteractionSource() }, null, onClick = pick)
        .pixelBox(Color(if (on) theme.yellow else theme.purpleDark), Color(if (on) theme.pink else theme.purple), 2.dp).padding(6.dp, 5.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val color = if (on) theme.ink else if (set.complete) theme.mint else theme.onInkSoft
            Label(if (main) "MAIN SET" else "SUBSET", size = 10.sp, display = true, bold = true, color = color, maxLines = 1)
            if (set.complete) Label(" ✓", size = 10.sp, bold = true, color = color, maxLines = 1)
        }
        Label(if (main) "${set.unlocked} / ${set.total}" else "${set.title} ${set.unlocked}/${set.total}", size = 12.sp, bold = true,
            color = if (on) theme.ink else theme.onInkSoft, align = TextAlign.Center, maxLines = 1)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Rows(page: AchievementPage, modifier: Modifier) {
    if (page.rows.isEmpty()) return Label(page.emptyText, modifier.padding(vertical = 8.dp), size = 14.sp, color = Look.theme.onInkSoft)
    val state = remember(page) { LazyListState() }
    LaunchedEffect(page, page.row, page.opened[page.row]) {
        if (page.row == page.pointed) return@LaunchedEffect
        page.pointed = -1
        // Once it is laid out, as a row that shows its whole text is higher.
        withFrameNanos { }
        val (heading, item) = page.place(page.row)
        fun shown(index: Int) = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
        if (heading < state.firstVisibleItemIndex || (shown(heading)?.offset ?: 0) < 0) return@LaunchedEffect state.scrollToItem(heading)
        // Below, only as far as the lower edge.
        val near = shown(item) != null
        if (!near) state.scrollToItem(item)
        val over = shown(item)?.let { it.offset + it.size - state.layoutInfo.viewportEndOffset } ?: 0
        if (over > 0 || !near) state.scrollBy(over.toFloat())
    }
    LazyColumn(modifier.fillMaxWidth(), state) {
        var start = 0
        page.sections.forEachIndexed { s, (name, list) ->
            val from = start
            item { Label(name.uppercase(), Modifier.padding(top = if (s == 0) 0.dp else 16.dp, bottom = 2.dp), size = 10.sp, display = true, bold = true, color = Look.theme.onInkSoft, spacing = 0.08.em) }
            items(list.size) { i ->
                val row = from + i
                AchievementRow(list[i], on = page.row == row, open = page.opened[row] == true, Modifier.padding(top = 6.dp)
                    .onPointerEvent(PointerEventType.Move) { page.pointed = row; page.row = row }
                    .clickable(remember { MutableInteractionSource() }, null) { page.pointed = row; page.row = row; page.pick() })
            }
            start += list.size
        }
    }
}

@Composable
private fun AchievementRow(a: AchievementSets.Achievement, on: Boolean, open: Boolean, modifier: Modifier) {
    val theme = Look.theme
    // On the yellow of the picked row everything is dark.
    fun ink(usual: Int) = if (on) theme.ink else usual
    Row(modifier.fillMaxWidth().pixelBox(Color(if (on) theme.yellow else theme.purpleDark), Color(if (on) theme.pink else theme.purple), 2.dp).padding(10.dp, 7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).pixelBox(Color(theme.purpleDark), Color(theme.onInkSoft), 2.dp).padding(2.dp)) {
            rememberBadge(a.badge)?.let { Image(it, null, Modifier.fillMaxSize(), alpha = if (a.unlocked) 1f else 160 / 255f, colorFilter = if (a.unlocked) null else grey) }
        }
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Label(a.title, size = 13.5.sp, bold = true, color = ink(if (a.unlocked) theme.onInk else theme.onInkSoft), maxLines = if (open) Int.MAX_VALUE else 1)
            Label(a.description, size = 11.5.sp, color = ink(theme.onInkSoft), maxLines = if (open) Int.MAX_VALUE else 2)
            if (!a.unlocked && a.progress.isNotBlank()) Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Bar(a.percent / 100, Modifier.size(110.dp, 8.dp))
                Label(a.progress, Modifier.padding(start = 6.dp), size = 11.sp, bold = true, color = ink(theme.yellow), maxLines = 1)
            }
        }
        if (a.unlocked && a.unlockTime > 0) Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("✓ ", size = 10.sp, bold = true, color = ink(theme.mint), maxLines = 1)
            Label(remember(a) { SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(a.unlockTime * 1000)).uppercase() }, size = 9.sp, display = true, bold = true, color = ink(theme.mint), maxLines = 1, spacing = 0.08.em)
        }
        Label("${a.points}", Modifier.padding(start = 8.dp).background(Color(if (on) theme.ink else if (a.unlocked) theme.yellow else theme.purple)).padding(6.dp, 3.dp),
            size = 10.sp, display = true, bold = true, color = if (on) theme.yellow else if (a.unlocked) theme.ink else theme.onInk, maxLines = 1)
    }
}

private val grey = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
