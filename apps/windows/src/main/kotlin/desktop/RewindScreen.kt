package desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.RewindPicture
import com.khumam.gbaduo.emu.RewindShot
import kotlin.math.abs
import kotlin.math.roundToInt
import org.jetbrains.skia.Image
import org.jetbrains.skia.SamplingMode

/** The moments the rewind screen shows, oldest first and ending with now, and the one looked at. [rate]: the game's frames a second. */
class RewindChoice(val shots: List<RewindShot<RewindPicture>>, private val rate: Double) {
    var at by mutableStateOf(shots.lastIndex)
        private set
    /** One was picked, and the game is on its way there. */
    var leaving = false

    fun pick(index: Int) { if (!leaving) at = index.coerceIn(shots.indices) }
    fun move(by: Int) = pick(at + by)

    /** To the moment nearest to 5 seconds earlier (-1) or later (1), at least one step. */
    fun jump(direction: Int) {
        val target = secondsAgo(at) - direction * JUMP_SECONDS
        val nearest = shots.indices.minBy { abs(secondsAgo(it) - target) }
        pick(if (nearest == at) at + direction else nearest)
    }

    fun secondsAgo(index: Int) = ((shots.last().frame - shots[index].frame) / rate).toFloat()

    /** How long ago the picked moment was, to the half second. */
    val label: String get() {
        val seconds = secondsAgo(at)
        val halves = (seconds * 2).roundToInt()
        return when {
            seconds <= 0f -> "Now"
            halves >= 120 -> "${halves / 120} min ${halves / 2 % 60} s ago"
            halves == 2 -> "1 second ago"
            else -> "${halves / 2}${if (halves % 2 == 0) "" else ".5"} seconds ago"
        }
    }

    private companion object { const val JUMP_SECONDS = 5f }
}

/** Where things are on a rewind screen of [size], as on the phone (its RewindView): the picked moment, and below it the strip, the bar and the buttons. */
private class RewindLayout(val size: Size, /** Width / height of a picture on the strip. */ val aspect: Float) {
    val panelHeight = minOf(size.height * 0.334f, size.width * 0.25f)
    val panelTop = size.height - panelHeight
    val strip = Rect(0f, panelTop + panelHeight * 0.19f, size.width, panelTop + panelHeight * 0.70f)
    private val chosen = Size(strip.height * aspect, strip.height)
    private val other = Size(chosen.width * THUMB, chosen.height * THUMB)
    private val gap = other.width * 0.1f
    /** From one picture to the next. */
    val step = other.width + gap
    /** How many fit on each side of the picked one, and one that is cut off. */
    val around = (size.width / 2 / step).toInt() + 1

    /** The picture [steps] after the picked one. */
    fun place(steps: Int): Rect {
        val it = if (steps == 0) chosen else other
        val away = if (steps == 0) 0f else (chosen.width + other.width) / 2 + gap + (abs(steps) - 1) * step
        return Rect(Offset(size.width / 2 + (if (steps < 0) -away else away) - it.width / 2, strip.center.y - it.height / 2), it)
    }

    private companion object { /** The other pictures' size beside the picked one. */ const val THUMB = 0.74f }
}

/** A button's name and what it does, and where it was drawn. */
private class Hint(val key: String, val does: String, val click: (() -> Unit)? = null) { var at = Rect.Zero }

/**
 * Rewind as in Nintendo's classic game apps, the phone app's screen: the game is paused under pictures of the last moments,
 * and runs on from the one picked here. Nothing in it changes until then. It lies over the game, so a companion beside it stays.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun RewindScreen(session: Session, choice: RewindChoice) {
    val text = rememberTextMeasurer()
    val controller = LastUsed.now == LastUsed.CONTROLLER
    val hints = remember(session, choice, controller, Pad.device) {
        fun key(button: Int, keyboard: String) = if (controller) Pad.short(button) else keyboard
        listOf(
            Hint("← →", "Move"),
            Hint(if (controller) "${Pad.short(Pad.LEFT_BUTTON)} ${Pad.short(Pad.RIGHT_BUTTON)}" else "PgUp PgDn", "Jump 5 s"),
            Hint(key(Pad.A, "Enter"), "Play from here", session::playFromRewind),
            Hint(key(Pad.B, "Esc"), "Cancel", session::cancelRewind),
        )
    }
    fun layout(width: Number, height: Number) =
        RewindLayout(Size(width.toFloat(), height.toFloat()), shotAspect(session, choice.shots.last().picture))
    Canvas(Modifier.fillMaxSize()
        .onPointerEvent(PointerEventType.Scroll) { event ->
            val by = event.changes.first().scrollDelta.run { if (abs(x) > abs(y)) x else y }
            if (by != 0f) choice.move(if (by > 0) 1 else -1)
            event.changes.forEach { it.consume() }
        }
        .pointerInput(session, choice, hints) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val place = layout(size.width, size.height)
                val onStrip = down.position.y >= place.strip.top && down.position.y < place.strip.bottom
                val from = choice.at
                var dragging = false
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    change.consume()
                    val moved = change.position.x - down.position.x
                    if (onStrip && abs(moved) > viewConfiguration.touchSlop) dragging = true
                    if (dragging) choice.pick(from - (moved / place.step).roundToInt())
                    if (change.pressed) continue
                    if (dragging) break
                    if (onStrip) (-place.around..place.around).firstOrNull { place.place(it).contains(change.position) }?.let { steps ->
                        if (from + steps in choice.shots.indices) choice.pick(from + steps)
                    } else hints.firstOrNull { it.at.contains(down.position) && it.at.contains(change.position) }?.click?.invoke()
                    break
                }
            }
        }
    ) { drawRewind(session, choice, layout(size.width, size.height), hints, text) }
}

private fun DrawScope.drawRewind(session: Session, choice: RewindChoice, place: RewindLayout, hints: List<Hint>, text: TextMeasurer) {
    val theme = Look.theme
    val ink = Color(theme.ink)
    val edge = maxOf(1.5f, size.width * 0.0035f).coerceAtMost(place.panelHeight * 0.02f)
    fun frame(at: Rect, color: Int, width: Float, outside: Boolean = false) {
        val by = if (outside) -width / 2 else width / 2
        drawRect(Color(color), Offset(at.left + by, at.top + by), Size(at.width - by * 2, at.height - by * 2), style = Stroke(width))
    }

    // Opaque: the game is under it.
    drawRect(Color(ink.red * 0.65f, ink.green * 0.65f, ink.blue * 0.65f), size = Size(size.width, place.panelTop))
    val margin = place.panelTop * 0.04f
    val screens = shownScreens(session, choice)
    val each = screensIn(Rect(margin, margin, size.width - margin, place.panelTop - margin), screens.size, shownNow(session, choice)?.let { shownAspect(session) } ?: shotAspect(session, choice.shots[choice.at].picture))
    screens.zip(each) { screen, at -> screen.draw(this, session, at) }
    each.forEach { frame(it, theme.purpleLight, edge * 1.3f, outside = true) }

    drawRect(ink, Offset(0f, place.panelTop), Size(size.width, place.panelHeight))
    drawRect(Color(theme.purpleLight), Offset(0f, place.panelTop), Size(size.width, edge))
    val title = text.measure(choice.label.uppercase(), style(place.panelHeight * 0.115f, theme.yellow, display = true), maxLines = 1, softWrap = false)
    drawText(title, topLeft = Offset((size.width - title.size.width) / 2, place.panelTop + (place.panelHeight * 0.19f - title.size.height) / 2))

    for (i in maxOf(0, choice.at - place.around)..minOf(choice.shots.lastIndex, choice.at + place.around)) {
        val at = place.place(i - choice.at)
        val picked = i == choice.at
        val picture = choice.shots[i].picture
        drawRect(Color.Black, at.topLeft, at.size)
        val shown = fit(at.size, shotAspect(session, picture))
        Shown(picture.screen(if (session.isDs && session.dsLayout == DsLayout.BOTTOM) 1 else 0).image, kept(session), smooth = true)
            .draw(this, session, Rect(at.center - Offset(shown.width / 2, shown.height / 2), shown))
        if (!picked) drawRect(Color(0x61000000), at.topLeft, at.size)
        frame(at, if (picked) theme.yellow else theme.purple, if (picked) edge * 1.4f else edge * 0.7f)
    }

    val left = size.width * 0.12f
    val right = size.width * 0.88f
    val at = left + (right - left) * choice.at / choice.shots.lastIndex.coerceAtLeast(1)
    val top = place.panelTop + place.panelHeight * 0.75f
    val bar = place.panelHeight * 0.03f
    drawRect(Color(theme.purpleDark), Offset(left, top), Size(right - left, bar))
    drawRect(Color(theme.purpleLight), Offset(left, top), Size(at - left, bar))
    drawRect(Color(theme.yellow), Offset(at - bar * 0.6f, top - bar * 0.7f), Size(bar * 1.2f, bar * 2.4f))

    drawHints(place, hints, text)
}

private fun DrawScope.drawHints(place: RewindLayout, hints: List<Hint>, text: TextMeasurer) {
    fun measure(size: Float): List<Pair<TextLayoutResult, TextLayoutResult>> = hints.map {
        text.measure(it.key, style(size, Look.theme.ink), maxLines = 1, softWrap = false) to text.measure(it.does, style(size, Look.theme.onInk), maxLines = 1, softWrap = false)
    }
    // A key's box has 0.4 of a letter's height beside its name and after it, and 1.3 to the next one.
    fun width(all: List<Pair<TextLayoutResult, TextLayoutResult>>, letter: Float) =
        all.sumOf { (key, does) -> key.size.width + does.size.width + letter * 1.2 }.toFloat() + letter * 1.3f * (all.size - 1)
    var letter = place.panelHeight * 0.093f
    var all = measure(letter)
    val most = size.width * 0.96f
    if (width(all, letter) > most) { letter *= most / width(all, letter); all = measure(letter) }
    val height = place.panelHeight * 0.125f
    val top = place.panelTop + place.panelHeight * 0.845f
    var x = (size.width - width(all, letter)) / 2
    all.forEachIndexed { i, (key, does) ->
        val start = x
        val box = key.size.width + letter * 0.8f
        drawRect(Color(Look.theme.yellow), Offset(x, top), Size(box, height))
        drawText(key, topLeft = Offset(x + letter * 0.4f, top + (height - key.size.height) / 2))
        x += box + letter * 0.4f
        drawText(does, topLeft = Offset(x, top + (height - does.size.height) / 2))
        x += does.size.width
        hints[i].at = Rect(start - letter * 0.65f, place.strip.bottom, x + letter * 0.65f, size.height)
        x += letter * 1.3f
    }
}

private fun DrawScope.style(pixels: Float, color: Int, display: Boolean = false) =
    TextStyle(Color(color), pixels.toSp(), FontWeight.Medium.takeIf { !display }, fontFamily = if (display) Look.display else Look.body)

/** One screen of the game at one moment: the part [from] (of 1) of [image]. */
private class Shown(val image: Image, val from: Rect, val smooth: Boolean) {
    fun draw(scope: DrawScope, session: Session, at: Rect) = scope.drawIntoCanvas {
        val canvas = it.nativeCanvas
        // The whole picture goes a little over the edges where a border is cut off.
        val whole = Rect(Offset(at.left - from.left * at.width / from.width, at.top - from.top * at.height / from.height), Size(at.width / from.width, at.height / from.height))
        val sampling = if (smooth && (Console.current.drawnByGpu || image.width > at.width)) SamplingMode.LINEAR else SamplingMode.DEFAULT
        canvas.save()
        canvas.clipRect(org.jetbrains.skia.Rect.makeLTRB(at.left, at.top, at.right, at.bottom))
        if (Finish.wanted(session)) Finish.draw(canvas, session, image, whole, sampling)
        else canvas.drawImageRect(image, org.jetbrains.skia.Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
            org.jetbrains.skia.Rect.makeLTRB(whole.left, whole.top, whole.right, whole.bottom), sampling, null, true)
        canvas.restore()
    }
}

private val WHOLE = Rect(0f, 0f, 1f, 1f)

/** What the game's own picture shows of the console's: N64 games have a black border that is cut off. */
private fun kept(session: Session): Rect = session.frame?.run { Rect(Offset(keptLeft, keptTop), Size(keptWidth, keptHeight)) } ?: WHOLE

/** The game's own picture, when now is picked: finer than the one kept for the strip. */
private fun shownNow(session: Session, choice: RewindChoice): Frame? = session.frame.takeIf { choice.at == choice.shots.lastIndex }

/** The screens of the picked moment: one, or the DS's that the player has on. */
private fun shownScreens(session: Session, choice: RewindChoice): List<Shown> {
    val now = shownNow(session, choice)
    val all = if (now != null) listOfNotNull(now.main, now.bottom).map { Shown(it.image, WHOLE, smooth = it.width > Console.current.frameWidth * 2) }
    else choice.shots[choice.at].picture.screens.map { Shown(it.image, kept(session), smooth = true) }
    if (!session.isDs || all.size < 2) return all.take(1)
    return when (session.dsLayout) { DsLayout.BOTH -> all; DsLayout.TOP -> all.take(1); DsLayout.BOTTOM -> all.drop(1) }
}

/** [count] screens of this shape in [room], one above the other or side by side, whichever is bigger. */
private fun screensIn(room: Rect, count: Int, aspect: Float): List<Rect> {
    val stacked = fit(Size(room.width, room.height / count), aspect)
    val beside = fit(Size(room.width / count, room.height), aspect)
    val down = stacked.width >= beside.width
    val each = if (down) stacked else beside
    val all = if (down) Size(each.width, each.height * count) else Size(each.width * count, each.height)
    val first = room.center - Offset(all.width / 2, all.height / 2)
    return List(count) { Rect(first + if (down) Offset(0f, each.height * it) else Offset(each.width * it, 0f), each) }
}

/** Width over height of a kept picture on screen, as [shownAspect] is for the game's own. */
private fun shotAspect(session: Session, picture: RewindPicture): Float {
    val screen = picture.screens[0]
    val own = screen.width.toFloat() / screen.height
    val frame = session.frame
    val widened = screen.width.toFloat() / Console.current.frameWidth
    if (widened > 1f && Console.current in listOf(Console.GBA, Console.SNES, Console.NES)) return wideAspect(session, widened, own)
    val picked = session.aspect.ratio?.takeIf { !session.isDs }
    if (session.wideShown || frame?.wide == true) return 16f / 9f
    return picked ?: (Console.current.displayAspect ?: own) * (frame?.keptWidth ?: 1f) / (frame?.keptHeight ?: 1f)
}
