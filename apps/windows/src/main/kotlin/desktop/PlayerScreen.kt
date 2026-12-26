package desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khumam.gbaduo.companion.CompanionController
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.GbaKeys
import java.awt.event.KeyEvent
import java.io.File
import java.text.DateFormat
import java.util.Date
import javax.swing.SwingUtilities
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo

/** Where the companion goes. */
enum class CompanionPlace(val label: String) {
    /** As on the phone: below the game on a tall screen, only the game on a wide one. */
    AUTO("Follow the screen"),
    BESIDE("Beside the game"), BELOW("Below the game"), WINDOW("In its own window")
}

/** A running game: what its windows show and what their keys do. UI thread, except where the emulator calls back. */
class Session(private val game: Game, private val pack: PackManifest?) {
    private val prefs = AppFiles.context.getSharedPreferences("player", android.content.Context.MODE_PRIVATE)

    val title get() = game.title
    val hasPack get() = pack != null
    val controller = CompanionController(AppFiles.context, game.title, game.gameCode, game.crc32)

    var picture by mutableStateOf<Picture?>(null)
        private set
    var menu by mutableStateOf<Menu?>(null)
        private set
    var note by mutableStateOf<String?>(null)
        private set
    private var noteAt = 0L
    var fullscreen by mutableStateOf(false)
    var place by mutableStateOf(
        CompanionPlace.entries.firstOrNull { it.name == prefs.getString("companion_place", null) } ?: CompanionPlace.AUTO)
        private set
    /** The window is taller than wide. */
    var tall by mutableStateOf(false)
        private set
    /** Set when the player hid or showed the companion by hand; until the window changes shape. */
    private var shownByHand by mutableStateOf<Boolean?>(null)
    val companionShown get() = hasPack && (shownByHand ?: (place != CompanionPlace.AUTO || tall))
    /** Only the game on a tall window: drawn sideways, the way to fill a tablet that is turned while it streams. */
    val sideways get() = hasPack && tall && !companionShown

    fun shaped(isTall: Boolean) { if (isTall != tall) { tall = isTall; shownByHand = null } }
    fun toggleCompanion() { if (hasPack) shownByHand = !companionShown; open(null) }

    private var typing = false
    private val held = HashSet<Int>()

    /** Another program is in front: it has the keyboard and the controller. */
    var away = false
        set(value) {
            field = value
            if (value) { held.clear(); emulator.keys = 0; emulator.fastForward = false }
            playPad()
        }

    private var padHeld = 0
    /** Buttons that did something in the menu: not the game's until they are let go. */
    private var padSpent = 0

    private fun onPad(pressed: Int) {
        val new = pressed and padHeld.inv()
        padHeld = pressed
        padSpent = padSpent and pressed
        if (!away) {
            if (menu != null) {
                padSpent = padSpent or pressed
                when {
                    new and Pad.UP != 0 -> move(-1)
                    new and Pad.DOWN != 0 -> move(1)
                    new and Pad.A != 0 -> rows()[row].second()
                    new and Pad.B != 0 -> open(if (menu == Menu.MAIN) null else Menu.MAIN)
                    new and (Pad.LEFT_TRIGGER or Pad.START) != 0 -> open(null)
                }
            } else {
                if (new and Pad.LEFT_TRIGGER != 0) open(Menu.MAIN)
                if (new and Pad.RIGHT_STICK != 0) toggleCompanion()
            }
        }
        playPad()
    }

    private fun playPad() {
        val pressed = if (away || menu != null) 0 else padHeld and padSpent.inv()
        emulator.padKeys = Pad.gameKeys(pressed)
        emulator.padFastForward = pressed and Pad.RIGHT_TRIGGER != 0
    }

    enum class Menu { MAIN, SAVE, LOAD, PLACE }

    private val emulator = Emulator(
        game, pack,
        onPicture = { SwingUtilities.invokeLater { picture = it } },
        onSnapshot = { SwingUtilities.invokeLater { controller.update(it) } },
        onActionResult = { SwingUtilities.invokeLater { controller.applyScriptResult(it) } },
        onFailed = { SwingUtilities.invokeLater { say(it) } },
    )

    init {
        controller.onUiChange = emulator::setUi
        controller.onScriptCall = emulator::call
        controller.onTextFocus = { typing = it; if (it) emulator.keys = 0 }
        if (pack != null) controller.showPack(pack, File(AppFiles.packsDir, pack.id))
    }

    fun start() {
        emulator.start()
        Pad.watch { SwingUtilities.invokeLater { onPad(it) } }
    }

    /** Stops the game and waits for its save to be written. */
    fun end() {
        emulator.ending = true
        emulator.join(5_000)
    }

    fun say(text: String) { note = text; noteAt = System.nanoTime() }
    fun clearNote() { if (note != null && System.nanoTime() - noteAt > 3_000_000_000) note = null }

    fun open(next: Menu?) {
        if (next != null) padSpent = padHeld
        menu = next
        row = 0
        emulator.paused = next != null
        emulator.keys = 0
        playPad()
    }

    /** The menu's row that the arrow keys or the controller are on. */
    var row by mutableStateOf(0)
    /** Closes the player. */
    var onQuit = {}

    private fun move(by: Int) { row = (row + by).mod(rows().size) }

    fun rows(): List<Pair<String, () -> Unit>> = when (menu) {
        null -> emptyList()
        Menu.MAIN -> buildList {
            add("Resume" to { open(null) })
            if (hasPack) add((if (companionShown) "Game only" else "Show companion") to ::toggleCompanion)
            add("Save state" to { open(Menu.SAVE) })
            add("Load state" to { open(Menu.LOAD) })
            if (hasPack) add("Companion: ${place.label.lowercase()}" to { open(Menu.PLACE) })
            add((if (fullscreen) "Leave full screen" else "Full screen") to { fullscreen = !fullscreen; open(null) })
            add("Restart game" to ::restart)
            add("Quit" to { onQuit() })
        }
        Menu.SAVE -> (1..5).map { slot -> slotLabel(slot) to { save(slot) } }
        Menu.LOAD -> (1..5).map { slot -> slotLabel(slot) to { load(slot) } }
        Menu.PLACE -> CompanionPlace.entries.map { it.label to { choose(it) } }
    }

    fun choose(next: CompanionPlace) {
        place = next
        shownByHand = null
        prefs.edit().putString("companion_place", next.name).apply()
        open(null)
    }

    fun save(slot: Int) { emulator.saveState(slot) { ok -> SwingUtilities.invokeLater { say(if (ok) "Saved to slot $slot" else "Couldn't save") } }; open(null) }
    fun load(slot: Int) { emulator.loadState(slot) { ok -> SwingUtilities.invokeLater { say(if (ok) "Loaded slot $slot" else "Slot $slot is empty") } }; open(null) }
    fun restart() { emulator.restart(); open(null) }
    fun slotLabel(slot: Int): String = emulator.stateTime(slot).takeIf { it > 0 }
        ?.let { "Slot $slot   " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it)) } ?: "Slot $slot   empty"

    /**
     * True when the key was the game's or the player's, false to let a companion text field have it. Keys come from the
     * windows themselves (see play()): Compose stops passing them on once a click on the companion clears its focus.
     */
    fun onKey(event: KeyEvent): Boolean {
        if (typing && menu == null) return false
        val down = when (event.id) {
            KeyEvent.KEY_PRESSED -> true
            KeyEvent.KEY_RELEASED -> false
            else -> return false
        }
        // A held key repeats its press: the shortcuts only take the first.
        val first = down && held.add(event.keyCode)
        if (!down) held.remove(event.keyCode)
        if (menu != null) when (event.keyCode) {
            KeyEvent.VK_UP -> { if (down) move(-1); return true }
            KeyEvent.VK_DOWN -> { if (down) move(1); return true }
            KeyEvent.VK_ENTER -> { if (first) rows()[row].second(); return true }
        }
        KEYS[event.keyCode]?.let { bit ->
            if (menu == null && (first || !down)) emulator.keys = if (down) emulator.keys or bit else emulator.keys and bit.inv()
            return true
        }
        when (event.keyCode) {
            KeyEvent.VK_TAB -> emulator.fastForward = down
            KeyEvent.VK_ESCAPE -> if (first) open(if (menu == null) Menu.MAIN else null)
            KeyEvent.VK_F5 -> if (first) save(1)
            KeyEvent.VK_F8 -> if (first) load(1)
            KeyEvent.VK_F10 -> if (first) toggleCompanion()
            KeyEvent.VK_F11 -> if (first) fullscreen = !fullscreen
            else -> return false
        }
        return true
    }

    companion object {
        val KEYS = mapOf(
            KeyEvent.VK_UP to GbaKeys.UP, KeyEvent.VK_DOWN to GbaKeys.DOWN,
            KeyEvent.VK_LEFT to GbaKeys.LEFT, KeyEvent.VK_RIGHT to GbaKeys.RIGHT,
            KeyEvent.VK_X to GbaKeys.A, KeyEvent.VK_Z to GbaKeys.B, KeyEvent.VK_S to GbaKeys.X, KeyEvent.VK_A to GbaKeys.Y,
            KeyEvent.VK_Q to GbaKeys.L, KeyEvent.VK_W to GbaKeys.R, KeyEvent.VK_ENTER to GbaKeys.START, KeyEvent.VK_BACK_SPACE to GbaKeys.SELECT,
        )
    }
}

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
                val picture = minOf(this@BoxWithConstraints.maxWidth / gameAspect(session), this@BoxWithConstraints.maxHeight / 2)
                GamePicture(session, Modifier.height(picture).fillMaxWidth())
                Box(Modifier.weight(1f).fillMaxWidth()) { Companion(session) }
            }
            else -> GamePicture(session, Modifier.fillMaxSize())
        }
        session.note?.let {
            Label(it, Modifier.align(Alignment.BottomStart).padding(16.dp).background(Color(Look.theme.ink)).padding(14.dp, 9.dp),
                size = 13.sp, color = Look.theme.onInk)
        }
        session.menu?.let {
            CompositionLocalProvider(LocalDensity provides Density(density.density * menuScale, density.fontScale)) { GameMenu(session, it) }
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
    ?: session.picture?.let { it.width.toFloat() / it.height }
    ?: (Console.current.frameWidth.toFloat() / Console.current.frameHeight)

@Composable
private fun GamePicture(session: Session, modifier: Modifier) {
    val picture = session.picture
    val image = remember(picture) {
        picture?.let {
            Bitmap().apply {
                installPixels(ImageInfo(it.width, it.height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE), it.pixels, it.width * 4)
            }.asComposeImageBitmap()
        }
    }
    // Without a keyboard (a tablet streaming the PC), a tap on the game is the way to the menu.
    Canvas(modifier.pointerInput(session) { detectTapGestures { session.open(Session.Menu.MAIN) } }) {
        image ?: return@Canvas
        val aspect = gameAspect(session)
        val width = minOf(size.width, size.height * aspect)
        val height = width / aspect
        drawImage(image,
            dstOffset = IntOffset(((size.width - width) / 2).toInt(), ((size.height - height) / 2).toInt()),
            dstSize = IntSize(width.toInt(), height.toInt()), filterQuality = FilterQuality.None)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun GameMenu(session: Session, menu: Session.Menu) {
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { session.open(null) },
        contentAlignment = Alignment.Center) {
        // A click between the rows is not a click beside the menu.
        Column(Modifier.width(380.dp).pointerInput(Unit) { detectTapGestures { } }.background(Color(Look.theme.lavender)).border(3.dp, Color(Look.theme.ink)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label(when (menu) {
                Session.Menu.MAIN -> session.title
                Session.Menu.SAVE -> "Save state"
                Session.Menu.LOAD -> "Load state"
                Session.Menu.PLACE -> "Companion"
            }, Modifier.padding(bottom = 6.dp), size = 16.sp, bold = true, display = true, maxLines = 2)
            session.rows().forEachIndexed { i, (text, action) ->
                PixelButton(text, Modifier.fillMaxWidth().onPointerEvent(PointerEventType.Move) { session.row = i }, lightUp = false, fill = if (i == session.row) Look.theme.yellow else Look.theme.whiteSoft,
                    align = Alignment.CenterStart, onClick = action)
            }
        }
    }
}
