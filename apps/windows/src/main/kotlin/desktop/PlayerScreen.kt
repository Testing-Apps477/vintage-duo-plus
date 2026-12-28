package desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khumam.gbaduo.companion.CompanionMode
import com.khumam.gbaduo.emu.AspectRatio
import com.khumam.gbaduo.emu.Console
import kotlinx.coroutines.delay
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.SamplingMode

@Composable
fun PlayerScreen(session: Session) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF101014))) {
        val isTall = maxHeight > maxWidth
        SideEffect { session.shaped(isTall) }
        // Sideways, it is laid out for the turned screen and drawn a quarter clockwise. Clicks turn with it.
        val shape = if (session.sideways) Modifier.requiredSize(maxHeight, maxWidth).rotate(90f) else Modifier.fillMaxSize()
        Box(shape.align(Alignment.Center)) { Player(session) }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Player(session: Session) {
    // In full screen the mouse brings up the way out, for a moment.
    var moved by remember { mutableStateOf(0) }
    var bar by remember { mutableStateOf(false) }
    LaunchedEffect(moved) { if (moved > 0) { bar = true; delay(2_500); bar = false } }
    BoxWithConstraints(Modifier.fillMaxSize().onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) { moved++ }) {
        // Big enough for a finger on a tablet's full resolution.
        val menuScale = (minOf(maxWidth, maxHeight) / 900.dp).coerceIn(1f, 2.5f)
        val density = LocalDensity.current
        LaunchedEffect(session.wide) { session.applyWide() }
        LaunchedEffect(session.companionTakesRoom) { session.fitWideView() }
        when (session.arrangement) {
            CompanionPlace.BESIDE -> Row(Modifier.fillMaxSize()) {
                GamePicture(session, Modifier.weight(1.12f).fillMaxHeight())
                Box(Modifier.weight(1f).fillMaxHeight()) { Companion(session) }
            }
            CompanionPlace.BELOW -> Column(Modifier.fillMaxSize()) {
                // The game as wide as the window, as long as that leaves the companion its half.
                val wide = if (session.isDs && session.dsLayout == DsLayout.BOTH) shownAspect(session) * 2 else shownAspect(session)
                val picture = minOf(this@BoxWithConstraints.maxWidth / wide, this@BoxWithConstraints.maxHeight / 2)
                GamePicture(session, Modifier.height(picture).fillMaxWidth())
                Box(Modifier.weight(1f).fillMaxWidth()) { Companion(session) }
            }
            else -> GamePicture(session, Modifier.fillMaxSize())
        }
        session.guide?.Overlay()
        session.note?.let {
            Label(it, Modifier.align(Alignment.BottomStart).padding(16.dp).background(Color(Look.theme.ink)).padding(14.dp, 9.dp),
                size = 13.sp, color = Look.theme.onInk)
        }
        session.performance?.let {
            Label(it, Modifier.align(Alignment.TopStart).padding(8.dp).background(Color(0xaa000000)).padding(8.dp, 4.dp), size = 12.sp, color = 0xFFFFFFFF.toInt(), bold = true)
        }
        session.popups.complete?.let { SetComplete(it, session.played) { session.popups.close() } }
        session.rewinding?.let { RewindScreen(session, it) }
        if (bar && session.fullscreen && session.menu == null && session.rewinding == null) {
            CompositionLocalProvider(LocalDensity provides Density(density.density * menuScale, density.fontScale)) {
                Row(Modifier.align(Alignment.TopEnd).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelButton("Menu", onClick = session::openMain)
                    if (session.hasPack) PixelButton(if (session.guide != null) (if (session.companionShown) "Hide guide" else "Guide") else if (session.companionShown) "Game only" else "Companion", onClick = session::toggleCompanion)
                    PixelButton("Window") { session.fullscreen = false }
                    PixelButton("Exit game", fill = Look.theme.coral) { session.onQuit() }
                }
            }
        }
        session.menu?.let {
            CompositionLocalProvider(LocalDensity provides Density(density.density * menuScale, density.fontScale)) { MenuWindow(it, onOutside = it.back) }
        }
    }
}

/** The pack's screen, with Android's hold time: Artemis lets go of the button after 550 ms to make a right click. */
@Composable
fun Companion(session: Session) {
    if (session.companionMode == CompanionMode.BLANK_ART) {
        val cover = rememberCover(session.game)
        Box(Modifier.fillMaxSize().background(Color.Black).padding(32.dp), contentAlignment = Alignment.Center) {
            if (cover != null) Cover(cover, Modifier.fillMaxSize(0.6f), alpha = 0.35f)
            else Label(session.title, size = 22.sp, bold = true, display = true, color = 0xFF55555A.toInt())
        }
        return
    }
    TouchHold { session.controller.Content() }
}

/** [content] with Android's hold time. */
@Composable
fun TouchHold(content: @Composable () -> Unit) {
    val usual = LocalViewConfiguration.current
    val touch = remember(usual) { object : ViewConfiguration by usual { override val longPressTimeoutMillis = 400L } }
    CompositionLocalProvider(LocalViewConfiguration provides touch, content)
}

/** Width over height, as the console's screen showed the game or as the player wants it. */
private fun gameAspect(session: Session): Float = if (session.wideShown || session.frame?.wide == true) 16f / 9f else session.aspect.ratio?.takeIf { !session.isDs } ?: Console.current.displayAspect
    ?: session.frame?.aspect
    ?: (Console.current.frameWidth.toFloat() / Console.current.frameHeight)

/** The same for a Wide view picture, [widened] times as wide as the console's own: it is the world that fills the screen, so nothing is stretched. */
private fun wideAspect(session: Session, widened: Float, picture: Float): Float {
    val tv = Console.current.displayAspect ?: return picture
    return widened * if (session.aspect == AspectRatio.SQUARE_PIXELS) AspectRatio.SQUARE_PIXELS.ratio!! else tv
}

/** [gameAspect] of what is left of the picture without its black border, so the game keeps its proportions. */
private fun shownAspect(session: Session): Float {
    val frame = session.frame
    return when {
        frame != null && frame.widened > 1f -> wideAspect(session, frame.widened, frame.aspect)
        frame == null || session.aspect.ratio != null -> gameAspect(session)
        else -> gameAspect(session) * frame.keptWidth / frame.keptHeight
    }
}

/** A picture and where it goes in the game's room. */
private class Placed(val picture: Picture, val at: Rect, val touch: Boolean)

/** The console's own pixels: drawn sharp. Anything finer (a 3D console at several times its resolution) is drawn smooth. */
private fun sampling(picture: Picture, at: Rect): SamplingMode = when {
    picture.width == at.width.toInt() -> SamplingMode.DEFAULT // a shader drew it for this size
    picture.width > at.width -> FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)
    picture.width > Console.current.frameWidth * 2 || Console.current.drawnByGpu -> SamplingMode.LINEAR
    else -> SamplingMode.DEFAULT
}

private fun fit(room: Size, aspect: Float): Size {
    val width = minOf(room.width, room.height * aspect)
    return Size(width, width / aspect)
}

/** The biggest size where every pixel of the console is a whole number of the screen's; as is when not even one fits. */
private fun whole(size: Size, height: Int): Size {
    val times = (size.height / height).toInt()
    return if (times < 1) size else Size(size.width * (height * times) / size.height, (height * times).toFloat())
}

private fun place(session: Session, frame: Frame, room: Size): List<Placed> {
    val aspect = shownAspect(session)
    val lines = if (Console.current.drawnByGpu) Math.round(Console.current.frameHeight * frame.keptHeight) else frame.main.height
    fun fit(room: Size, aspect: Float, screens: Int = 1): Size = when {
        session.aspect == AspectRatio.STRETCH && !session.isDs && frame.widened <= 1f -> room
        session.integer -> whole(desktop.fit(room, aspect), (if (session.isDs) Console.current.frameHeight else lines) * screens)
        else -> desktop.fit(room, aspect)
    }
    fun centred(picture: Picture, within: Rect, touch: Boolean = false): Placed {
        val size = fit(within.size, aspect)
        return Placed(picture, Rect(within.topLeft + Offset((within.width - size.width) / 2, (within.height - size.height) / 2), size), touch)
    }
    val whole = Rect(Offset.Zero, room)
    val bottom = frame.bottom ?: return listOf(centred(frame.main, whole))
    return when (session.dsLayout) {
        DsLayout.TOP -> listOf(centred(frame.main, whole))
        DsLayout.BOTTOM -> listOf(centred(bottom, whole, touch = true))
        DsLayout.BOTH -> {
            // One above the other or side by side, whichever is bigger here.
            val stacked = fit(room, aspect / 2, screens = 2)
            val beside = fit(room, aspect * 2)
            if (stacked.width >= beside.width / 2) {
                val left = (room.width - stacked.width) / 2
                val top = (room.height - stacked.height) / 2
                val each = Size(stacked.width, stacked.height / 2)
                listOf(Placed(frame.main, Rect(Offset(left, top), each), false), Placed(bottom, Rect(Offset(left, top + each.height), each), true))
            } else {
                val left = (room.width - beside.width) / 2
                val top = (room.height - beside.height) / 2
                val each = Size(beside.width / 2, beside.height)
                listOf(Placed(frame.main, Rect(Offset(left, top), each), false), Placed(bottom, Rect(Offset(left + each.width, top), each), true))
            }
        }
    }
}

/** The game, with what RetroAchievements says over it: the companion beside it stays clear. */
@Composable
private fun GamePicture(session: Session, modifier: Modifier) = Box(modifier) {
    GamePicture(session)
    AchievementOverlay(session.popups)
}

@Composable
private fun GamePicture(session: Session) {
    // Without a keyboard (a tablet streaming the PC), a tap on the game is the way to the menu; on the DS's bottom screen it is the stylus.
    var room by remember { mutableStateOf(IntSize.Zero) }
    session.frame?.let { frame ->
        val at = place(session, frame, Size(room.width.toFloat(), room.height.toFloat())).first().at
        LaunchedEffect(at.size) { session.setDrawn(at.width.toInt(), at.height.toInt()) }
    }
    Canvas(Modifier.fillMaxSize().onSizeChanged { room = it; session.setRoom(it.width, it.height) }.pointerInput(session) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val room = Size(size.width.toFloat(), size.height.toFloat())
            val screen = session.frame?.let { place(session, it, room) }?.firstOrNull { it.touch && it.at.contains(down.position) }?.at
            if (screen == null) {
                if (waitForUpOrCancellation() != null) session.openMain()
                return@awaitEachGesture
            }
            fun touch(at: Offset, held: Boolean) = session.touch(((at.x - screen.left) / screen.width * 256).toInt(), ((at.y - screen.top) / screen.height * 192).toInt(), held)
            touch(down.position, true)
            down.consume()
            var last = down.position
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                last = change.position
                change.consume()
                if (!change.pressed) break
                touch(last, true)
            }
            touch(last, false)
        }
    }) {
        val frame = session.frame ?: return@Canvas
        session.drawn(frame)
        drawIntoCanvas { canvas ->
            for (it in place(session, frame, size)) if (Finish.wanted(session)) Finish.draw(canvas.nativeCanvas, session, it.picture.image, it.at, sampling(it.picture, it.at))
            else canvas.nativeCanvas.drawImageRect(it.picture.image,
                org.jetbrains.skia.Rect.makeWH(it.picture.width.toFloat(), it.picture.height.toFloat()),
                org.jetbrains.skia.Rect.makeLTRB(it.at.left, it.at.top, it.at.right, it.at.bottom), sampling(it.picture, it.at), null, true)
        }
    }
}

/** The game runs on from the moment picked here; nothing changes until then. */
@Composable
private fun RewindScreen(session: Session, choice: RewindChoice) {
    val shot = choice.shots[choice.at]
    Column(Modifier.fillMaxSize().background(Color(0xE6101014)).pointerInput(Unit) { detectTapGestures { } }.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val ago = choice.secondsAgo(choice.at)
        Label(if (choice.at == choice.shots.lastIndex) "Now" else "%.0f seconds ago".format(ago), size = 18.sp, bold = true, display = true, color = Look.theme.onInk)
        Canvas(Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp)) {
            val screens = shot.picture.screens
            val room = Size(size.width, size.height / screens.size)
            val widened = screens[0].width.toFloat() / Console.current.frameWidth
            val each = fit(room, if (widened > 1f && Console.current in listOf(Console.GBA, Console.SNES, Console.NES)) wideAspect(session, widened, screens[0].width.toFloat() / screens[0].height) else gameAspect(session))
            drawIntoCanvas { canvas -> screens.forEachIndexed { i, screen ->
                val left = (room.width - each.width) / 2
                val top = (size.height - each.height * screens.size) / 2 + each.height * i
                canvas.nativeCanvas.drawImageRect(screen.image, org.jetbrains.skia.Rect.makeWH(screen.width.toFloat(), screen.height.toFloat()),
                    org.jetbrains.skia.Rect.makeXYWH(left, top, each.width, each.height), SamplingMode.DEFAULT, null, true)
            } }
        }
        val strip = rememberLazyListState(choice.at)
        LaunchedEffect(choice.at) { strip.animateScrollToItem((choice.at - 2).coerceAtLeast(0)) }
        LazyRow(Modifier.fillMaxWidth(), strip, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            itemsIndexed(choice.shots) { i, it ->
                val screen = it.picture.screens.first()
                Canvas(Modifier.size(96.dp, 72.dp).border(if (i == choice.at) 4.dp else 1.dp, Color(if (i == choice.at) Look.theme.yellow else Look.theme.onInkSoft)).clickable { choice.at = i }) {
                    drawIntoCanvas { canvas -> canvas.nativeCanvas.drawImageRect(screen.image, org.jetbrains.skia.Rect.makeWH(size.width, size.height)) }
                }
            }
        }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PixelButton("Earlier") { choice.move(-1) }
            PixelButton("Later") { choice.move(1) }
            PixelButton("Play from here", fill = Look.theme.yellow) { session.playFromRewind() }
            PixelButton("Cancel") { session.closeRewind() }
        }
    }
}
