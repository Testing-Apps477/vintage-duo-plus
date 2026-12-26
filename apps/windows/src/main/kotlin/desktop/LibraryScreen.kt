package desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.library.Platform

/** The library window: every game as its cartridge. */
@Composable
fun LibraryScreen(
    games: List<Game>?,
    packs: Map<Game, PackManifest>,
    message: String?,
    onAddFolder: () -> Unit,
    onImportPack: () -> Unit,
    onSettings: () -> Unit,
    onGetPack: (Game) -> Unit,
    onPlay: (Game) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf<Platform?>(null) }
    var picked by remember { mutableStateOf<Game?>(null) }
    val shown = games.orEmpty().filter {
        (platform == null || it.platform == platform) && it.title.contains(query.trim(), ignoreCase = true)
    }
    val selected = picked?.takeIf { it in shown } ?: shown.firstOrNull()
    Column(Modifier.fillMaxSize().graphPaper()) {
        Row(Modifier.fillMaxWidth().padding(24.dp, 18.dp, 24.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("Vintage ", size = 26.sp, bold = true, display = true, color = Look.theme.purple)
            Label("Duo Plus", size = 26.sp, bold = true, display = true)
            Spacer(Modifier.weight(1f))
            Box(Modifier.width(240.dp).background(Color(Look.theme.whiteSoft)).border(3.dp, Color(Look.theme.ink)).padding(12.dp, 10.dp)) {
                if (query.isEmpty()) Label("Search games", size = 13.sp, color = Look.theme.inkSoft)
                BasicTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    textStyle = TextStyle(Color(Look.theme.ink), 13.sp, fontFamily = Look.body), cursorBrush = SolidColor(Color(Look.theme.ink)))
            }
            Spacer(Modifier.width(10.dp))
            PixelButton("Add game folder", onClick = onAddFolder)
            Spacer(Modifier.width(10.dp))
            PixelButton("Import pack", onClick = onImportPack)
            Spacer(Modifier.width(10.dp))
            PixelButton("Settings", onClick = onSettings)
        }
        Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val present = games.orEmpty().map { it.platform }.distinct().sortedBy { it.ordinal }
            if (present.size > 1) (listOf<Platform?>(null) + present).forEach { p ->
                PixelButton(p?.label ?: "All", size = 12.sp, outline = 2.dp,
                    fill = if (p == platform) Look.theme.yellow else Look.theme.whiteSoft) { platform = p }
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (shown.isEmpty()) {
                    Label(
                        when {
                            games == null -> "Reading your games…"
                            games.isEmpty() -> "Pick Add game folder and choose where your games are.\nGBA, GB, GBC, SNES, NES, N64 and DS, zipped or not,\nand PlayStation and PSP discs (.chd, .cue, .pbp, .iso, .cso)."
                            else -> "No game matches."
                        },
                        Modifier.align(Alignment.Center), align = TextAlign.Center, size = 15.sp, color = Look.theme.inkSoft)
                }
                LazyVerticalGrid(GridCells.Adaptive(158.dp), contentPadding = PaddingValues(24.dp, 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(shown, key = { it.file.path }) { game ->
                        Cartridge(game, game in packs, game == selected) { if (game == selected) onPlay(game) else picked = game }
                    }
                }
            }
            if (selected != null) Details(selected, packs[selected], { onGetPack(selected) }) { onPlay(selected) }
        }
        Row(Modifier.fillMaxWidth().background(Color(Look.theme.ink)).padding(24.dp, 8.dp)) {
            Label(message ?: "${games.orEmpty().size} games", size = 12.sp, color = Look.theme.onInk)
            Spacer(Modifier.weight(1f))
            Label("Click a game to pick it, click again to play", size = 12.sp, color = Look.theme.onInkSoft)
        }
    }
}

@Composable
private fun Details(game: Game, pack: PackManifest?, onGetPack: () -> Unit, onPlay: () -> Unit) {
    Column(Modifier.width(290.dp).fillMaxHeight().padding(0.dp, 16.dp, 24.dp, 16.dp).background(Color(Look.theme.lavender))
        .border(3.dp, Color(Look.theme.ink)).padding(18.dp)) {
        Label(game.title, size = 18.sp, bold = true)
        Spacer(Modifier.height(4.dp))
        Label(listOf(game.platform.label, game.gameCode).filter { it.isNotBlank() }.joinToString(" · "), size = 12.sp, color = Look.theme.inkSoft)
        Spacer(Modifier.height(18.dp))
        Label("Companion", size = 13.sp, display = true, color = Look.theme.purple)
        Spacer(Modifier.height(6.dp))
        if (pack != null) {
            Label(pack.name, size = 13.sp, bold = true)
            Label("Version ${pack.version}", size = 12.sp, color = Look.theme.inkSoft)
        } else {
            Label("None installed for this game.", size = 13.sp, color = Look.theme.inkSoft)
            Spacer(Modifier.height(10.dp))
            PixelButton("Get from the web", Modifier.fillMaxWidth(), onClick = onGetPack)
        }
        Spacer(Modifier.weight(1f))
        PixelButton("Play", Modifier.fillMaxWidth(), fill = Look.theme.yellow, size = 17.sp, onClick = onPlay)
    }
}

/** The phone app's cartridge (CartridgeView): the console's shell with a label for the title. */
@Composable
private fun Cartridge(game: Game, hasPack: Boolean, selected: Boolean, onClick: () -> Unit) {
    val t = Look.theme
    val shell = Color(when (game.platform) { Platform.GBA -> t.purple; Platform.GBC -> t.yellow; else -> t.screen })
    val accents = listOf(t.yellow, t.coral, t.pink, t.mint, t.purpleLight)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Box(Modifier.fillMaxWidth().aspectRatio(0.78f).clickable(source, null, onClick = onClick).drawBehind {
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
        if (selected || hovered) drawPath(body, Color(if (selected) t.yellow else t.yellowSoft), style = Stroke(11.dp.toPx()))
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
                Box(Modifier.fillMaxSize().padding(6.dp), contentAlignment = Alignment.Center) {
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
