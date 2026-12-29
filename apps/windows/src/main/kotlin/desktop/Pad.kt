package desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.awt.AWTEvent
import java.awt.Point
import java.awt.Toolkit
import java.awt.event.MouseEvent
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.math.abs

/** The controllers connected: any kind SDL knows, over USB, Bluetooth or a stream. See native/pad/pad.c. */
object Pad {
    const val UP = 0x1
    const val DOWN = 0x2
    const val LEFT = 0x4
    const val RIGHT = 0x8
    const val START = 0x10
    const val BACK = 0x20
    const val LEFT_STICK = 0x40
    const val RIGHT_STICK = 0x80
    const val LEFT_BUTTON = 0x100
    const val RIGHT_BUTTON = 0x200
    const val A = 0x1000
    const val B = 0x2000
    const val X = 0x4000
    const val Y = 0x8000
    const val LEFT_TRIGGER = 1 shl 16
    const val RIGHT_TRIGGER = 1 shl 17
    /** The Xbox, PlayStation or Home button. */
    const val HOME = 1 shl 18
    const val DIRECTIONS = UP or DOWN or LEFT or RIGHT

    /** Whose names the buttons have. A, B, X and Y are told apart by what is printed on them, Cross being A and Circle B. */
    enum class Kind { XBOX, PLAYSTATION, NINTENDO }

    /** One controller: [id] is the same every time it is connected. */
    data class Device(val id: String, val name: String, val kind: Kind)

    private val NAMES = mapOf(
        UP to "D-pad up", DOWN to "D-pad down", LEFT to "D-pad left", RIGHT to "D-pad right", START to "Start", BACK to "Back button",
        LEFT_STICK to "left stick click", RIGHT_STICK to "right stick click", LEFT_BUTTON to "LB", RIGHT_BUTTON to "RB",
        A to "A button", B to "B button", X to "X button", Y to "Y button", LEFT_TRIGGER to "LT", RIGHT_TRIGGER to "RT", HOME to "Xbox button",
        1 shl 19 to "Share", 1 shl 20 to "touchpad click", 1 shl 21 to "right paddle 1", 1 shl 22 to "left paddle 1", 1 shl 23 to "right paddle 2", 1 shl 24 to "left paddle 2")
    private val PLAYSTATION = mapOf(A to "Cross", B to "Circle", X to "Square", Y to "Triangle", LEFT_BUTTON to "L1", RIGHT_BUTTON to "R1",
        LEFT_TRIGGER to "L2", RIGHT_TRIGGER to "R2", LEFT_STICK to "L3", RIGHT_STICK to "R3", START to "Options", BACK to "Share", HOME to "PS button", 1 shl 19 to "Mute")
    private val NINTENDO = mapOf(LEFT_BUTTON to "L", RIGHT_BUTTON to "R", LEFT_TRIGGER to "ZL", RIGHT_TRIGGER to "ZR", START to "Plus", BACK to "Minus",
        HOME to "Home", 1 shl 19 to "Capture")

    fun name(button: Int, kind: Kind = Kind.XBOX): String = when (kind) {
        Kind.XBOX -> null
        Kind.PLAYSTATION -> PLAYSTATION[button]
        Kind.NINTENDO -> NINTENDO[button]
    } ?: NAMES[button] ?: "button"

    /** For a line of help: "A", "Cross". */
    fun short(button: Int): String = name(button, device?.kind ?: Kind.XBOX).removeSuffix(" button")

    /** The buttons held, and the sticks as x and y of the left one, then the right one (-1..1, y down). */
    class State(val pressed: Int, val sticks: FloatArray) {
        /** The D-pad as the left stick would press it. */
        val leftAsPad: Int get() {
            var out = 0
            if (sticks[0] < -0.5f) out = out or LEFT
            if (sticks[0] > 0.5f) out = out or RIGHT
            if (sticks[1] < -0.5f) out = out or UP
            if (sticks[1] > 0.5f) out = out or DOWN
            return out
        }
    }

    val NOTHING = State(0, FloatArray(4))

    /** The one being played with: the last one a button was pressed on. Null with none connected. */
    var device by mutableStateOf<Device?>(null)
        private set
    /** Every one connected now. */
    var connected by mutableStateOf<List<Device>>(emptyList())
        private set

    /** Only while a window of ours is in front: a controller belongs to one program at a time. */
    @Volatile var wanted = true

    private external fun start(): Boolean
    private external fun stop()
    private external fun poll(out: LongArray): Int
    private external fun describe(id: Long): String?

    /**
     * Watches the controllers for as long as the program runs. On the UI thread, [onDevice] tells when another one is played
     * with, or none, and [onChange] what is pressed on it.
     */
    fun watch(onDevice: (Device?) -> Unit, onChange: (State) -> Unit) {
        LastUsed.watch()
        if (runCatching { System.loadLibrary("vdp_pad") }.isFailure) return
        Thread({ run(onDevice, onChange) }, "controller").apply { isDaemon = true; start() }
    }

    private fun run(onDevice: (Device?) -> Unit, onChange: (State) -> Unit) {
        val seen = LongArray(3 * 8)
        val known = HashMap<Long, Device>()
        var ids = emptyList<Long>()
        var current = -1L
        var lastPressed = 0
        var lastSticks = 0L
        var running = false
        var unwanted = 0L
        var started = 0L
        var found = 0L
        /** Held since before we had the controller, as when a button just closed the game: nothing until let go. */
        var spent = 0
        fun tell(pressed: Int, sticks: Long) {
            if (pressed == lastPressed && sticks == lastSticks) return
            val new = pressed and lastPressed.inv() != 0
            lastPressed = pressed
            lastSticks = sticks
            val state = State(pressed, axes(sticks))
            SwingUtilities.invokeLater { if (new || state.leftAsPad != 0) LastUsed.now = LastUsed.CONTROLLER; onChange(state) }
        }
        while (true) {
            if (!wanted) {
                tell(0, 0)
                found = 0
                // Not at once: another window of ours may be about to open.
                if (running && System.nanoTime() - unwanted > 1_000_000_000) { stop(); running = false; known.clear(); ids = emptyList() }
                Thread.sleep(50)
                continue
            }
            unwanted = System.nanoTime()
            if (!running) {
                running = start()
                if (!running) { Thread.sleep(2_000); continue }
                started = System.nanoTime()
            }
            val count = poll(seen)
            // It takes a moment to find them.
            if (count == 0 && System.nanoTime() - started < 1_500_000_000) { Thread.sleep(20); continue }
            val now = List(count) { seen[it * 3] }
            if (now != ids) {
                ids = now
                known.keys.retainAll(now.toSet())
                now.forEach { id -> if (id !in known) describe(id)?.let { known[id] = parse(it) } }
                val all = now.mapNotNull(known::get)
                all.forEach(Pads::remember)
                SwingUtilities.invokeLater { connected = all }
            }
            // Back from another program, the same one goes on.
            if (current !in ids) known.entries.firstOrNull { it.value == device }?.let { current = it.key }
            val next = pick(seen, count, current)
            if (next != current || count > 0 && known[next] != device) {
                tell(0, 0)
                current = next
                val picked = known[next]
                if (picked != device) SwingUtilities.invokeAndWait { device = picked; onDevice(picked) }
            }
            val at = ids.indexOf(current)
            if (at < 0) tell(0, 0) else {
                val pressed = seen[at * 3 + 1].toInt()
                if (found == 0L) found = System.nanoTime()
                spent = if (System.nanoTime() - found < 300_000_000) pressed else spent and pressed
                tell(pressed and spent.inv(), seen[at * 3 + 2])
            }
            Thread.sleep(if (count > 0) 4 else 200)
        }
    }

    /** Which of the [count] controllers in [seen] is played with: [current] until it is let go of and another one is pressed. */
    internal fun pick(seen: LongArray, count: Int, current: Long): Long {
        fun busy(i: Int) = seen[i * 3 + 1] != 0L || axes(seen[i * 3 + 2]).any { abs(it) > 0.6f }
        val at = (0 until count).firstOrNull { seen[it * 3] == current }
        val pressed = (0 until count).firstOrNull { it != at && busy(it) }
        return when {
            at != null && (busy(at) || pressed == null) -> current
            pressed != null -> seen[pressed * 3]
            count > 0 -> seen[0]
            else -> -1
        }
    }

    /**
     * What [describe] says, "vendor|product|kind|serial number|name", as a controller. PlayStation and Nintendo ones have a
     * number of their own, so two alike are told apart; of the others Windows only tells the model.
     */
    internal fun parse(text: String): Device {
        val (vendor, product, kind, serial, name) = text.split('|', limit = 5)
        val model = SAME["$vendor$product"] ?: "$vendor$product"
        val number = serial.filter { it.isLetterOrDigit() }.lowercase()
        return Device(if (number.isEmpty()) model else "$model-$number", name, Kind.entries.first { it.name.equals(kind, ignoreCase = true) })
    }

    /** Xbox controllers have another number over Bluetooth than with a cable: they are known by the cable's. */
    private val SAME = mapOf(
        "045e02e0" to "045e02ea", "045e02fd" to "045e02ea", "045e0b20" to "045e02ea", // One S
        "045e0b13" to "045e0b12", // Series X and S
        "045e0b05" to "045e0b00", "045e0b22" to "045e0b00", // Elite Series 2
    )

    internal fun axes(packed: Long): FloatArray {
        val out = FloatArray(4) { (packed shr (it * 16)).toShort() / 32767f }
        for (i in 0..2 step 2) {
            val length = kotlin.math.hypot(out[i], out[i + 1])
            // Past the dead zone it starts from nothing, so a small push is a small push.
            val scale = if (length < DEAD_ZONE) 0f else (length - DEAD_ZONE) / (1 - DEAD_ZONE) / length
            out[i] = (out[i] * scale).coerceIn(-1f, 1f)
            out[i + 1] = (out[i + 1] * scale).coerceIn(-1f, 1f)
        }
        return out
    }

    private const val DEAD_ZONE = 0.2f
}

/** What the player used last. With a controller or the keyboard the picked thing is lit up; with a mouse what is under it. */
enum class LastUsed {
    MOUSE, KEYBOARD, CONTROLLER;

    companion object {
        var now by mutableStateOf(MOUSE)
        private var mouse: Point? = null

        fun watch() = Toolkit.getDefaultToolkit().addAWTEventListener({ event ->
            if (event is MouseEvent) {
                // A window opening under a mouse that lies still sends these too.
                val at = event.locationOnScreen
                if (event.id == MouseEvent.MOUSE_PRESSED || mouse.let { it != null && it != at }) now = MOUSE
                mouse = at
            } else if (event.id == java.awt.event.KeyEvent.KEY_PRESSED) now = KEYBOARD
        }, AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK or AWTEvent.KEY_EVENT_MASK)
    }
}

/** Presses a held direction, or one of [more], again and again, as a keyboard does. */
class PadRepeat(private val press: (Int) -> Unit) {
    var more = 0
    private var held = 0
    private val timer = Timer(90) { press(held) }.apply { initialDelay = 400 }

    /** [new]: just pressed, [now]: everything held. */
    fun follow(new: Int, now: Int) {
        val all = Pad.DIRECTIONS or more
        val direction = now and all
        if (new and all != 0) { held = direction; timer.restart() }
        else if (direction and held != held || direction == 0) stop()
    }

    fun stop() { held = 0; timer.stop() }
}
