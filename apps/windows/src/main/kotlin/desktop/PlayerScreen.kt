package desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khumam.gbaduo.emu.Console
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

@Composable
private fun Player(session: Session) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Big enough for a finger on a tablet's full resolution.
        val menuScale = (minOf(maxWidth, maxHeight) / 900.dp).coerceIn(1f, 2.5f)
        val density = LocalDensity.current
        val arranged = when {
            !session.companionShown -> null
            session.place == CompanionPlace.AUTO -> if (session.tall) CompanionPlace.BELOW else CompanionPlace.BESIDE
            else -> session.place
        }
        when (arranged) {
            CompanionPlace.BESIDE -> Row(Modifier.fillMaxSize()) {
                GamePicture(session, Modifier.weight(1.12f).fillMaxHeight())
                Box(Modifier.weight(1f).fillMaxHeight()) { Companion(session) }
            }
            CompanionPlace.BELOW -> Column(Modifier.fillMaxSize()) {
                // The game as wide as the window, as long as that leaves the companion its half.
                val wide = if (session.isDs && session.dsLayout == DsLayout.BOTH) gameAspect(session) * 2 else gameAspect(session)
                val picture = minOf(this@BoxWithConstraints.maxWidth / wide, this@BoxWithConstraints.maxHeight / 2)
                GamePicture(session, Modifier.height(picture).fillMaxWidth())
                Box(Modifier.weight(1f).fillMaxWidth()) { Companion(session) }
            }
            else -> GamePicture(session, Modifier.fillMaxSize())
        }
        session.note?.let {
            Label(it, Modifier.align(Alignment.BottomStart).padding(16.dp).background(Color(Look.theme.ink)).padding(14.dp, 9.dp),
                size = 13.sp, color = Look.theme.onInk)
        }
        session.popups.card?.let { AchievementCard(it, Modifier.align(Alignment.TopCenter).padding(16.dp)) }
        session.popups.progress?.let { AchievementCard(it, Modifier.align(Alignment.TopEnd).padding(12.dp), small = true) }
        session.menu?.let {
            CompositionLocalProvider(LocalDensity provides Density(density.density * menuScale, density.fontScale)) { MenuWindow(it, onOutside = it.back) }
        }
    }
}

/** The pack's screen, with Android's hold time: Artemis lets go of the button after 550 ms to make a right click. */
@Composable
fun Companion(session: Session) {
    val usual = LocalViewConfiguration.current
    val touch = remember(usual) { object : ViewConfiguration by usual { override val longPressTimeoutMillis = 400L } }
    CompositionLocalProvider(LocalViewConfiguration provides touch) { session.controller.Content() }
}

/** Width over height, as the console's screen showed the game. */
private fun gameAspect(session: Session): Float = Console.current.displayAspect
    ?: session.frame?.aspect
    ?: (Console.current.frameWidth.toFloat() / Console.current.frameHeight)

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

private fun place(session: Session, frame: Frame, room: Size): List<Placed> {
    val aspect = gameAspect(session)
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
            val stacked = fit(room, aspect / 2)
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

@Composable
private fun GamePicture(session: Session, modifier: Modifier) {
    // Without a keyboard (a tablet streaming the PC), a tap on the game is the way to the menu; on the DS's bottom screen it is the stylus.
    var room by remember { mutableStateOf(IntSize.Zero) }
    session.frame?.let { frame ->
        val at = place(session, frame, Size(room.width.toFloat(), room.height.toFloat())).first().at
        LaunchedEffect(at.size) { session.setDrawn(at.width.toInt(), at.height.toInt()) }
    }
    Canvas(modifier.onSizeChanged { room = it; session.setRoom(it.width, it.height) }.pointerInput(session) {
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
        drawIntoCanvas { canvas ->
            for (it in place(session, frame, size)) canvas.nativeCanvas.drawImageRect(it.picture.image,
                org.jetbrains.skia.Rect.makeWH(it.picture.width.toFloat(), it.picture.height.toFloat()),
                org.jetbrains.skia.Rect.makeLTRB(it.at.left, it.at.top, it.at.right, it.at.bottom), sampling(it.picture, it.at), null, true)
        }
    }
}
