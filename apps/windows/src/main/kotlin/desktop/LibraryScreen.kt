package desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.library.Platform
import com.khumam.gbaduo.library.ui.LibraryLayout

/** What the library's buttons do. */
class LibraryActions(
    val addFolder: () -> Unit,
    val packs: () -> Unit,
    val settings: () -> Unit,
    /** The room save states take. */
    val states: () -> Unit,
    val fullscreen: () -> Unit,
    val exit: () -> Unit,
    /** Everything else about one game: its pack, its cover, its saves. */
    val options: (Game) -> Unit,
    val changePack: (Game) -> Unit,
    val play: (Game) -> Unit,
)

/** The library window: every game as its cartridge. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun LibraryScreen(games: List<Game>?, packs: Map<Game, PackManifest>, message: String?, layout: LibraryLayout, isFullscreen: Boolean, actions: LibraryActions, open: (MenuPage?) -> Unit) {
    var query by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf<Platform?>(null) }
    var picked by remember { mutableStateOf<Game?>(null) }
    val shown = games.orEmpty().filter {
        (platform == null || it.platform == platform) && it.title.contains(query.trim(), ignoreCase = true)
    }
    val selected = picked?.takeIf { it in shown } ?: shown.firstOrNull()
    fun click(game: Game) { if (game == selected) actions.play(game) else picked = game }
    val present = games.orEmpty().map { it.platform }.distinct().sortedBy { it.ordinal }
    val first = remember { FocusRequester() }
    val firstButton = remember { FocusRequester() }
    val play = remember { FocusRequester() }
    FocusPage(if (shown.isEmpty()) firstButton else first, games != null,
        turn = { by -> val tabs = listOf<Platform?>(null) + present; platform = tabs[(tabs.indexOf(platform) + by).mod(tabs.size)] },
        search = {
            val field = MenuField("Title", query)
            open(MenuPage("Search games", listOf("Search" to { query = field.value; open(null) }, "Show every game" to { query = ""; open(null) }), back = { open(null) },
                fields = listOf(field)).also { it.type(0) })
        },
        menu = {
            open(MenuPage("Vintage Duo Plus", listOf("Settings" to { open(null); actions.settings() }, "Companion packs" to { open(null); actions.packs() },
                "Save states" to { open(null); actions.states() }, "Add games" to { open(null); actions.addFolder() }, (if (isFullscreen) "Leave full screen" else "Full screen") to { open(null); actions.fullscreen() },
                "Exit" to actions.exit), back = { open(null) }))
        })
    BoxWithConstraints(Modifier.fillMaxSize().graphPaper()) {
        // On an upright screen the game's details go below, and the buttons under the name.
        val wide = maxWidth >= 860.dp
        Column(Modifier.fillMaxSize()) {
            FlowRow(Modifier.fillMaxWidth().padding(24.dp, 18.dp, 24.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.align(Alignment.CenterVertically)) {
                    Label("Vintage ", size = 24.sp, bold = true, display = true, color = Look.theme.purple, maxLines = 1)
                    Label("Duo Plus", size = 24.sp, bold = true, display = true, maxLines = 1)
                }
                Box(Modifier.width(130.dp).background(Color(Look.theme.whiteSoft)).border(3.dp, Color(Look.theme.ink)).padding(12.dp, 10.dp)) {
                    if (query.isEmpty()) Label("Search games", size = 13.sp, color = Look.theme.inkSoft)
                    // A controller searches with Y.
                    BasicTextField(query, { query = it }, Modifier.fillMaxWidth().focusProperties { canFocus = LastUsed.now != LastUsed.CONTROLLER }, singleLine = true,
                        textStyle = TextStyle(Color(Look.theme.ink), 13.sp, fontFamily = Look.body), cursorBrush = SolidColor(Color(Look.theme.ink)))
                }
                PixelButton("Add games", at = firstButton, onClick = actions.addFolder)
                PixelButton("Companion packs", onClick = actions.packs)
                PixelButton("Save states", onClick = actions.states)
                PixelButton("Settings", onClick = actions.settings)
                PixelButton(if (isFullscreen) "Leave full screen" else "Full screen", onClick = actions.fullscreen)
                PixelButton("Exit", fill = Look.theme.coral, onClick = actions.exit)
            }
            FlowRow(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (present.size > 1) (listOf<Platform?>(null) + present).forEach { p ->
                    PixelButton(p?.label ?: "All", size = 12.sp, outline = 2.dp,
                        fill = if (p == platform) Look.theme.yellow else Look.theme.whiteSoft) { platform = p }
                }
            }
            val details = @Composable { modifier: Modifier ->
                if (selected != null) Details(selected, packs[selected], wide, modifier, play, { actions.changePack(selected) }, { actions.options(selected) }) { actions.play(selected) }
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                // Right of the last game are the picked one's buttons.
                Box(Modifier.weight(1f).fillMaxHeight().focusProperties { exit = { if (wide && it == FocusDirection.Right && selected != null) play else FocusRequester.Default } }.focusGroup()) {
                    if (shown.isEmpty()) Label(
                        when {
                            games == null -> "Reading your games…"
                            games.isEmpty() -> "Pick Add games and choose the folder your games are in.\nGBA, GB, GBC, SNES, NES, N64 and DS, zipped or not,\nand PlayStation and PSP discs (.chd, .cue, .pbp, .iso, .cso)."
                            else -> "No game matches."
                        },
                        Modifier.align(Alignment.Center), align = TextAlign.Center, size = 15.sp, color = Look.theme.inkSoft)
                    else when (layout) {
                        LibraryLayout.GRID -> LazyVerticalGrid(GridCells.Adaptive(158.dp), contentPadding = PaddingValues(24.dp, 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(shown, key = { it.file.path }) { game ->
                                Cartridge(game, game in packs, game == selected, Modifier.fillMaxWidth(), first, { picked = game }, { actions.options(game) }) { click(game) }
                            }
                        }
                        LibraryLayout.LIST -> LazyColumn(contentPadding = PaddingValues(24.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(shown, key = { it.file.path }) { game -> ListRow(game, game in packs, game == selected, first, { picked = game }, { actions.options(game) }) { click(game) } }
                        }
                        LibraryLayout.SHELF -> BoxWithConstraints(Modifier.fillMaxSize()) {
                            val height = (maxHeight - 48.dp).coerceIn(160.dp, 460.dp)
                            val state = rememberLazyListState()
                            LaunchedEffect(selected) { shown.indexOf(selected).takeIf { it >= 0 }?.let { state.animateScrollToItem((it - 1).coerceAtLeast(0)) } }
                            LazyRow(Modifier.align(Alignment.Center), state, contentPadding = PaddingValues(24.dp, 16.dp), horizontalArrangement = Arrangement.spacedBy(18.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                items(shown, key = { it.file.path }) { game ->
                                    Cartridge(game, game in packs, game == selected, Modifier.height(if (game == selected) height else height * 0.8f), first, { picked = game }, { actions.options(game) }) { click(game) }
                                }
                            }
                        }
                    }
                }
                if (wide) details(Modifier.width(290.dp).fillMaxHeight().padding(0.dp, 16.dp, 24.dp, 16.dp))
            }
            if (!wide) details(Modifier.fillMaxWidth().padding(24.dp, 0.dp, 24.dp, 14.dp))
            Row(Modifier.fillMaxWidth().background(Color(Look.theme.ink)).padding(24.dp, 8.dp)) {
                Label(message ?: "${games.orEmpty().size} games", Modifier.weight(1f), size = 12.sp, color = Look.theme.onInk, maxLines = 2)
                if (LastUsed.now == LastUsed.CONTROLLER) Label("${Pad.short(Pad.A)} plays, ${Pad.short(Pad.X)} more, ${Pad.short(Pad.Y)} searches, " +
                    "${Pad.short(Pad.LEFT_BUTTON)} and ${Pad.short(Pad.RIGHT_BUTTON)} change console, ${Pad.short(Pad.START)} is the menu", size = 12.sp, color = Look.theme.onInkSoft)
                else if (wide) Label("Click a game to pick it, click again to play", size = 12.sp, color = Look.theme.onInkSoft)
            }
        }
    }
}

/** The picked game: tall beside the games, or flat below them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Details(game: Game, pack: PackManifest?, tall: Boolean, modifier: Modifier, play: FocusRequester, onChangePack: () -> Unit, onOptions: () -> Unit, onPlay: () -> Unit) {
    val cover = rememberCover(game)
    val panel = modifier.background(Color(Look.theme.lavender)).border(3.dp, Color(Look.theme.ink)).padding(18.dp)
    val about = @Composable {
        Label(game.title, size = 18.sp, bold = true, maxLines = 3)
        Label(listOf(game.platform.label, game.gameCode).filter { it.isNotBlank() }.joinToString(" · "), Modifier.padding(top = 4.dp), size = 12.sp, color = Look.theme.inkSoft)
        Label("Companion", Modifier.padding(top = 14.dp, bottom = 4.dp), size = 13.sp, display = true, color = Look.theme.purple)
        Label(pack?.name ?: "None for this game", size = 13.sp, bold = pack != null, maxLines = 2)
        if (pack != null) Label("Version ${pack.version}", size = 12.sp, color = Look.theme.inkSoft)
    }
    if (tall) Column(panel) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (cover != null) Cover(cover, Modifier.fillMaxWidth().heightIn(max = 210.dp).padding(bottom = 14.dp))
            about()
        }
        PixelButton(if (pack == null) "Find a pack" else "Change pack", Modifier.fillMaxWidth().padding(top = 10.dp), onClick = onChangePack)
        PixelButton("More", Modifier.fillMaxWidth().padding(top = 8.dp), onClick = onOptions)
        PixelButton("Play", Modifier.fillMaxWidth().padding(top = 8.dp), fill = Look.theme.yellow, size = 17.sp, at = play, onClick = onPlay)
    } else Row(panel) {
        if (cover != null) Cover(cover, Modifier.width(120.dp).heightIn(max = 170.dp).padding(end = 14.dp))
        Column(Modifier.weight(1f)) {
            about()
            FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PixelButton("Play", fill = Look.theme.yellow, size = 15.sp, onClick = onPlay)
                PixelButton(if (pack == null) "Find a pack" else "Change pack", size = 15.sp, onClick = onChangePack)
                PixelButton("More", size = 15.sp, onClick = onOptions)
            }
        }
    }
}

/** Opens a game's options with the right button. */
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.options(open: () -> Unit) = onPointerEvent(PointerEventType.Press) { if (it.button == PointerButton.Secondary) open() }

@Composable
private fun ListRow(game: Game, hasPack: Boolean, selected: Boolean, at: FocusRequester, onFocus: () -> Unit, onOptions: () -> Unit, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Row(Modifier.fillMaxWidth().background(Color(if (selected) Look.theme.yellow else if (hovered && LastUsed.now == LastUsed.MOUSE) Look.theme.yellowSoft else Look.theme.whiteSoft)).border(2.dp, Color(Look.theme.ink))
        .options(onOptions).pressable(source, at.takeIf { selected }, onOptions, onFocus, onClick).padding(14.dp, 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(game.platform.label, Modifier.width(48.dp), size = 11.sp, bold = true, color = Look.theme.inkSoft)
        Label(game.title, Modifier.weight(1f), size = 14.sp, bold = true, maxLines = 1)
        if (hasPack) Label("PACK", Modifier.background(Color(Look.theme.pink)).border(2.dp, Color(Look.theme.ink)).padding(7.dp, 3.dp), size = 9.sp, display = true)
    }
}

/** The phone app's cartridge (CartridgeView): the console's shell with a label for the title. */
@Composable
private fun Cartridge(game: Game, hasPack: Boolean, selected: Boolean, modifier: Modifier, at: FocusRequester, onFocus: () -> Unit, onOptions: () -> Unit, onClick: () -> Unit) {
    val cover = rememberCover(game)
    val t = Look.theme
    val shell = Color(when (game.platform) { Platform.GBA -> t.purple; Platform.GBC -> t.yellow; else -> t.screen })
    val accents = listOf(t.yellow, t.coral, t.pink, t.mint, t.purpleLight)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Box(modifier.aspectRatio(0.78f).options(onOptions).pressable(source, at.takeIf { selected }, onOptions, onFocus, onClick).drawBehind {
        val inset = 7.dp.toPx()
        val left = inset; val top = inset; val right = size.width - inset; val bottom = size.height - inset
        val step = (right - left) * 0.09f
        val body = Path().apply {
            if (game.platform == Platform.GBA) {
                moveTo(left + step * 2, top); lineTo(right, top); lineTo(right, bottom); lineTo(left, bottom)
                lineTo(left, top + step * 2); lineTo(left + step, top + step * 2)
                lineTo(left + step, top + step); lineTo(left + step * 2, top + step)
            } else {
                moveTo(left, top); lineTo(right - step * 1.6f, top); lineTo(right, top + step * 1.6f)
                lineTo(right, bottom); lineTo(left, bottom)
            }
            close()
        }
        if (selected || hovered && LastUsed.now == LastUsed.MOUSE) drawPath(body, Color(if (selected) t.yellow else t.yellowSoft), style = Stroke(11.dp.toPx()))
        drawPath(body, shell)
        val w = right - left; val h = bottom - top
        clipPath(body) {
            val x = left + w * 0.62f; val band = w * 0.09f
            drawPath(Path().apply {
                moveTo(x, top); lineTo(x + band, top); lineTo(x + band - h * 0.55f, bottom); lineTo(x - h * 0.55f, bottom); close()
            }, Color.White.copy(alpha = 0.28f))
        }
        for (i in 0 until 3) drawRect(Color.Black.copy(alpha = 0.28f),
            Offset(left + w * 0.25f, top + h * (0.045f + i * 0.03f)), Size(w * 0.53f, 2.dp.toPx()))
        drawPath(body, Color(t.ink), style = Stroke(3.dp.toPx()))
    }) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(7.dp)) {
            Column(Modifier.offset(maxWidth * 0.07f, maxHeight * 0.17f).size(maxWidth * 0.86f, maxHeight * 0.76f)
                .background(Color(t.lavender)).border(2.dp, Color(t.ink))) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(0.15f)
                    .background(Color(accents[(game.title.hashCode() and 0x7fffffff) % accents.size])).padding(horizontal = 6.dp),
                    contentAlignment = Alignment.CenterStart) {
                    Label(SYSTEM_NAMES[game.platform] ?: game.platform.label, size = 8.sp, display = true, maxLines = 1)
                }
                Box(Modifier.fillMaxWidth().height(2.dp).background(Color(t.ink)))
                if (cover != null) Cover(cover, Modifier.fillMaxSize(), crop = true)
                else Box(Modifier.fillMaxSize().padding(6.dp), contentAlignment = Alignment.Center) {
                    Label(game.title, size = 12.sp, bold = true, display = true, align = TextAlign.Center, maxLines = 5)
                }
            }
            if (hasPack) Box(Modifier.align(Alignment.TopEnd).offset(3.dp, maxHeight * 0.11f).rotate(10f)
                .background(Color(t.pink)).border(2.dp, Color(t.ink)).padding(7.dp, 3.dp)) { Label("PACK", size = 9.sp, display = true) }
        }
    }
}

private val SYSTEM_NAMES = mapOf(
    Platform.GBA to "GAME BOY ADVANCE", Platform.GBC to "GAME BOY COLOR", Platform.GB to "GAME BOY",
    Platform.SNES to "SUPER NINTENDO", Platform.NES to "NINTENDO",
    Platform.N64 to "NINTENDO 64", Platform.NDS to "NINTENDO DS", Platform.PSX to "PLAYSTATION", Platform.PSP to "PSP")
