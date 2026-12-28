package desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khumam.gbaduo.companion.CatalogPack
import com.khumam.gbaduo.companion.CatalogStatus
import com.khumam.gbaduo.companion.Fetch
import com.khumam.gbaduo.companion.PackManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The pages that fill the library's window: the settings and the companion packs. */
@Composable
private fun Page(title: String, onBack: () -> Unit, turn: (Int) -> Unit, part: Any? = null, inside: FocusRequester? = null, content: @Composable () -> Unit) {
    val first = remember { FocusRequester() }
    FocusPage(inside ?: first, part = part, turn = turn)
    Column(Modifier.fillMaxSize().graphPaper()) {
        Row(Modifier.fillMaxWidth().padding(24.dp, 18.dp, 24.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelButton("Back", at = first, onClick = onBack)
            Spacer(Modifier.width(16.dp))
            Label(title, size = 24.sp, bold = true, display = true)
        }
        content()
    }
}

/** Buttons that wrap onto the next line when the window is narrow. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Tabs(tabs: List<T>, now: T, label: (T) -> String, modifier: Modifier = Modifier, onPick: (T) -> Unit) =
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tabs.forEach { PixelButton(label(it), size = 12.sp, outline = 2.dp, fill = if (it == now) Look.theme.yellow else Look.theme.whiteSoft) { onPick(it) } }
    }

@Composable
fun SettingsScreen(settings: Settings, at: Int, onSection: (Int) -> Unit, onBack: () -> Unit) {
    val first = remember { FocusRequester() }
    Page("Settings", onBack, { onSection((at + it).mod(settings.sections().size)) }, at, first) { Sections(settings, at, first, onSection) }
}

@Composable
private fun Sections(settings: Settings, at: Int, first: FocusRequester, onSection: (Int) -> Unit) {
    val sections = settings.sections()
    val section = sections[at.coerceIn(sections.indices)]
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 760.dp
        @Composable fun Rows() = LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(if (wide) 8.dp else 24.dp, 4.dp, 24.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(section.rows) { i, row -> SettingCard(row, first.takeIf { i == 0 }) }
            section.note?.let { note -> item { Label(note, Modifier.widthIn(max = 720.dp).padding(top = 6.dp), size = 12.sp, color = Look.theme.inkSoft) } }
        }
        if (wide) Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(230.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(24.dp, 4.dp, 8.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sections.forEachIndexed { i, s ->
                    PixelButton(s.title, Modifier.fillMaxWidth(), fill = if (s === section) Look.theme.yellow else Look.theme.whiteSoft, align = Alignment.CenterStart) { onSection(i) }
                }
            }
            Rows()
        } else Column(Modifier.fillMaxSize()) {
            Tabs(sections, section, { it.title }, Modifier.padding(24.dp, 4.dp, 24.dp, 14.dp)) { onSection(sections.indexOf(it)) }
            Rows()
        }
    }
}

@Composable
private fun SettingCard(row: SettingRow, at: FocusRequester?) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().background(Color(if (hovered && LastUsed.now == LastUsed.MOUSE) Look.theme.yellowSoft else Look.theme.whiteSoft)).border(3.dp, Color(Look.theme.ink))
        .pressable(source, at, onClick = row.pick).padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(row.title, size = 15.sp, bold = true)
            Label(row.value, Modifier.padding(top = 2.dp), size = 12.sp, color = Look.theme.inkSoft, maxLines = 2)
        }
        if (row.on != null) {
            Spacer(Modifier.width(14.dp))
            Box(Modifier.size(52.dp, 26.dp).background(Color(if (row.on) Look.theme.mint else Look.theme.screen)).border(2.dp, Color(Look.theme.ink)).padding(4.dp),
                contentAlignment = if (row.on) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.size(18.dp).background(Color(Look.theme.ink))) }
        } else Label("›", Modifier.padding(start = 14.dp), size = 22.sp, bold = true)
    }
}

private val PLATFORM_ORDER = listOf("GBA", "SNES", "NES", "DS", "N64", "PS1", "PSP")

/** Every companion pack there is, by console: the ones here and the ones on the web. */
@Composable
fun PacksScreen(say: (String) -> Unit, changed: () -> Unit, onImport: () -> Unit, version: Int, onBack: () -> Unit) {
    var turned by remember { mutableStateOf(0) }
    Page("Companion packs", onBack, { turned += it }) { Packs(say, changed, onImport, version, turned) { turned = 0 } }
}

/** [turned]: how many tabs LB and RB went on since [onTurned]. */
@Composable
private fun Packs(say: (String) -> Unit, changed: () -> Unit, onImport: () -> Unit, version: Int, turned: Int, onTurned: () -> Unit) {
    var web by remember { mutableStateOf<Fetch<List<CatalogPack>>?>(null) }
    var asked by remember { mutableStateOf(0) }
    var installed by remember { mutableStateOf<Map<String, PackManifest>>(emptyMap()) }
    var platform by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<CatalogPack?>(null) }
    LaunchedEffect(asked) { web = null; web = withContext(Dispatchers.IO) { Packs.catalog() } }
    LaunchedEffect(version) { installed = withContext(Dispatchers.IO) { AppFiles.packs.list().associateBy { it.id } } }
    LaunchedEffect(busy) {
        val pack = busy ?: return@LaunchedEffect
        val (_, text) = withContext(Dispatchers.IO) { Packs.install(pack) }
        say(text)
        busy = null
        changed()
    }

    val listed = (web as? Fetch.Ok)?.value.orEmpty()
    // The ones that aren't on the web, or all of them while there is no connection.
    val others = installed.values.filter { pack -> listed.none { it.id == pack.id } }.sortedWith(compareBy({ !Packs.isOwn(it.id) }, { it.name }))
    val platforms = listed.mapNotNull { it.platform }.distinct().sortedBy { PLATFORM_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }
    LaunchedEffect(turned) {
        if (turned == 0) return@LaunchedEffect
        val tabs = listOf<String?>(null) + platforms
        platform = tabs[(tabs.indexOf(platform) + turned).mod(tabs.size)]
        onTurned()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(24.dp, 0.dp, 24.dp, 6.dp), verticalAlignment = Alignment.Top) {
            Tabs(listOf<String?>(null) + platforms, platform, { it ?: "All" }, Modifier.weight(1f)) { platform = it }
            PixelButton("Import a file", size = 12.sp, outline = 2.dp, onClick = onImport)
        }
        when (val now = web) {
            null -> Label("Getting the list from the web…", Modifier.padding(24.dp, 6.dp), size = 13.sp, color = Look.theme.inkSoft)
            is Fetch.Failed -> Row(Modifier.padding(24.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("The web list: " + Packs.why(now), Modifier.weight(1f), size = 13.sp)
                PixelButton("Try again", size = 12.sp, outline = 2.dp) { asked++ }
            }
            is Fetch.Ok -> Unit
        }
        LazyVerticalGrid(GridCells.Adaptive(330.dp), contentPadding = PaddingValues(24.dp, 8.dp, 24.dp, 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (platform == null) items(others, key = { it.id }) { pack ->
                PackCard(pack.name, listOf("v${pack.version}", pack.author), "", Packs.isOwn(pack.id), "Installed", null, null) { Packs.remove(pack.id); changed() }
            }
            items(listed.filter { platform == null || it.platform == platform }, key = { it.id }) { pack ->
                val status = Packs.status(pack, installed)
                PackCard(pack.title, listOfNotNull(pack.platform.takeIf { platform == null }, "v${pack.version}", pack.author.ifBlank { null }, "can change the game".takeIf { pack.canModifyGame }),
                    pack.description, Packs.isOwn(pack.id),
                    when (status) { CatalogStatus.INSTALLED -> "Installed"; CatalogStatus.UPDATE -> "Version ${installed[pack.id]?.version} installed"; else -> null },
                    when {
                        busy == pack -> "Installing…"
                        status == CatalogStatus.NEW -> "Install"
                        status == CatalogStatus.UPDATE -> "Update"
                        else -> null
                    }, { if (busy == null) busy = pack }, if (pack.id in installed) ({ Packs.remove(pack.id); changed() }) else null)
            }
        }
    }
}

@Composable
private fun PackCard(title: String, about: List<String>, text: String, own: Boolean, state: String?, action: String?, onAction: (() -> Unit)?, onRemove: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().height(208.dp).background(Color(if (state != null) Look.theme.lavender else Look.theme.whiteSoft)).border(3.dp, Color(Look.theme.ink)).padding(14.dp)) {
        Label(title, size = 14.sp, bold = true, maxLines = 2)
        Label(about.filter { it.isNotBlank() }.joinToString(" · "), Modifier.padding(top = 2.dp), size = 11.sp, color = Look.theme.inkSoft, maxLines = 1)
        Label(text, Modifier.weight(1f).padding(vertical = 8.dp), size = 12.sp, maxLines = 5)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (own) Label("OURS", Modifier.background(Color(Look.theme.pink)).border(2.dp, Color(Look.theme.ink)).padding(7.dp, 3.dp), size = 9.sp, display = true)
            Label(state.orEmpty(), Modifier.weight(1f), size = 12.sp, bold = true, maxLines = 1)
            if (onRemove != null) PixelButton("Remove", size = 12.sp, outline = 2.dp, onClick = onRemove)
            if (action != null) PixelButton(action, size = 12.sp, outline = 2.dp, fill = Look.theme.yellow) { onAction?.invoke() }
        }
    }
}

/** The game's cover, once it is read; null without one. */
@Composable
fun rememberCover(game: Game): ImageBitmap? {
    var picture by remember(game) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(game, Covers.version) { picture = withContext(Dispatchers.IO) { Covers.load(game) } }
    return picture
}

@Composable
fun Cover(picture: ImageBitmap, modifier: Modifier = Modifier, crop: Boolean = false, alpha: Float = 1f) =
    Image(picture, null, modifier, contentScale = if (crop) ContentScale.Crop else ContentScale.Fit, alpha = alpha)
