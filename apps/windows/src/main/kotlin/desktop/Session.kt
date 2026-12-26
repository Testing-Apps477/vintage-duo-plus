package desktop

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.khumam.gbaduo.achievements.RetroAchievements
import com.khumam.gbaduo.companion.CompanionController
import com.khumam.gbaduo.companion.PackFingerprint
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.companion.WideControl
import com.khumam.gbaduo.companion.WideMode
import com.khumam.gbaduo.companion.WritePermission
import com.khumam.gbaduo.companion.WritePermissionControl
import com.khumam.gbaduo.disc.PsxSettings
import com.khumam.gbaduo.ds.DsSettings
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.EmuThread.WriteAccess
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.emu.NativeLibs
import com.khumam.gbaduo.emu.RewindSettings
import com.khumam.gbaduo.emu.WideSize
import com.khumam.gbaduo.n64.N64Settings
import com.khumam.gbaduo.n64.SixtyFps
import com.khumam.gbaduo.player.FastForwardSpeed
import com.khumam.gbaduo.player.GameSpeed
import com.khumam.gbaduo.player.PixelMenuDialog
import com.khumam.gbaduo.psp.PspSettings
import java.awt.event.KeyEvent
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities

/** Where the companion goes. */
enum class CompanionPlace(val label: String) {
    /** As on the phone: below the game on a tall screen, only the game on a wide one. */
    AUTO("Follow the screen"),
    BESIDE("Beside the game"), BELOW("Below the game"), WINDOW("In its own window")
}

/** Which of the DS's screens are shown. */
enum class DsLayout(val label: String) { BOTH("Both"), TOP("Top only"), BOTTOM("Bottom only") }

/** A running game: what its windows show and what their keys do. UI thread, except where the emulator calls back. */
class Session(private val game: Game, private val pack: PackManifest?) {
    private val context = AppFiles.context
    private val prefs = context.getSharedPreferences("player", Context.MODE_PRIVATE)
    private val console = game.platform.console
    val isDs = console == Console.NDS

    val title get() = game.title
    val hasPack get() = pack != null
    val controller = CompanionController(context, game.title, game.gameCode, game.crc32)
    val controls = Controls(console)

    var frame by mutableStateOf<Frame?>(null)
        private set
    private val newest = AtomicReference<Frame?>()
    private val shown = ArrayDeque<Frame>()

    var menu by mutableStateOf<MenuPage?>(null)
        private set
    var note by mutableStateOf<String?>(null)
        private set
    private var noteUntil = 0L
    val popups = AchievementPopups()

    var fullscreen by mutableStateOf(false)
    var place by mutableStateOf(
        CompanionPlace.entries.firstOrNull { it.name == prefs.getString("companion_place", null) } ?: CompanionPlace.AUTO)
        private set
    var dsLayout by mutableStateOf(DsLayout.entries.firstOrNull { it.name == prefs.getString("ds_layout", null) } ?: DsLayout.BOTH)
        private set
    /** The window is taller than wide. */
    var tall by mutableStateOf(false)
        private set
    /** Set when the player hid or showed the companion by hand; until the window changes shape. */
    private var shownByHand by mutableStateOf<Boolean?>(null)
    /** The DS has two screens of its own to fill a tall window with, so its companion waits to be asked for. */
    val companionShown get() = hasPack && (shownByHand ?: (place != CompanionPlace.AUTO || (tall && !isDs)))
    /** Only the game on a tall window: drawn sideways, the way to fill a tablet that is turned while it streams. */
    val sideways get() = hasPack && tall && !companionShown && !isDs

    fun shaped(isTall: Boolean) { if (isTall != tall) { tall = isTall; shownByHand = null } }
    fun toggleCompanion() { if (hasPack) shownByHand = !companionShown; close() }

    private var typing = false
    private val held = LinkedHashSet<Input>()
    private val heldKeys = HashSet<Int>()

    /** Another program is in front: it has the keyboard and the controller. */
    var away = false
        set(value) {
            field = value
            if (value) { held.clear(); heldKeys.clear() }
            publish()
        }

    private var pad = Pad.NOTHING
    /** Buttons that did something in the menu: not the game's until they are let go. */
    private var padSpent = 0
    /** Waiting for the key or button to put an input on. */
    private var capture: ((key: Int?, button: Int?) -> Unit)? = null

    private val consents by lazy { context.getSharedPreferences("pack_writes", Context.MODE_PRIVATE) }
    /** For this pack as it is now, in this game: an updated pack asks again. */
    private val consentKey by lazy { "%s %08x %s".format(pack!!.id, game.crc32, PackFingerprint.of(File(AppFiles.packsDir, pack.id))) }

    /** Any thread: the emulator's, or the shader's. */
    private fun present(next: Frame) {
        newest.getAndSet(next)?.close() ?: SwingUtilities.invokeLater {
            newest.getAndSet(null)?.let { fresh ->
                frame = fresh
                // What was drawn just now may still be on its way to the screen.
                shown += fresh
                if (shown.size > 4) shown.removeFirst().close()
            }
        }
    }

    private val shader = Shader(::present) { SwingUtilities.invokeLater { say(it) } }
    /** Set by the window: how big one screen of the game is drawn, for the shader to draw it that size. */
    fun setDrawn(width: Int, height: Int) = shader.setSize(width, height)

    /** The emulation thread. */
    private val emulator = Emulator(
        game, pack,
        onFrame = { next -> if (!shader.takes(next)) present(next) },
        onSnapshot = { SwingUtilities.invokeLater { controller.update(it) } },
        onActionResult = { SwingUtilities.invokeLater { controller.applyScriptResult(it) } },
        onConsentNeeded = { SwingUtilities.invokeLater { askConsent() } },
        onFailed = { why -> SwingUtilities.invokeLater {
            open(MenuPage(title, listOf("Close" to { onQuit() }), back = { onQuit() }, text = why))
        } },
    )

    init {
        controller.onUiChange = emulator::setUi
        controller.onScriptCall = { name, args ->
            when {
                WideControl.handles(name) -> setWide(WideControl.next(emulator.wideMode, args))
                WritePermissionControl.handles(name) -> SwingUtilities.invokeLater {
                    if (emulator.hardcore) say("Packs can't change games in hardcore mode.") else askConsent()
                }
                else -> emulator.call(name, args)
            }
        }
        controller.onTextFocus = { typing = it; if (it) { held.clear(); publish() } }
        if (pack != null) {
            controller.showPack(pack, File(AppFiles.packsDir, pack.id))
            val answer = if (pack.canWriteMemory) consents.getString(consentKey, null) else null
            emulator.writePermission = when {
                !pack.canWriteMemory -> WritePermission.NONE
                emulator.hardcore -> WritePermission.OFF
                answer == "yes" -> WritePermission.ALLOWED
                answer == "no" -> WritePermission.DENIED
                else -> WritePermission.ASK
            }
            emulator.writeAccess = when (emulator.writePermission) {
                WritePermission.ALLOWED -> WriteAccess.ALLOWED
                WritePermission.ASK -> WriteAccess.ASK
                else -> WriteAccess.NONE
            }
            emulator.wideMode = WideMode.entries.firstOrNull { it.name == emulator.settings.getString("wide_mode") } ?: WideMode.OFF
        }
        PixelMenuDialog.open = ::open
        Toast.show = ::say
    }

    fun start() {
        shader.choose(Shaders.of(console))
        RetroAchievements.init(context)
        RetroAchievements.addGameListener(popups)
        emulator.start()
        Pad.watch { SwingUtilities.invokeLater { onPad(it) } }
    }

    /** Stops the game and waits for its save to be written. */
    fun end() {
        emulator.ending = true
        emulator.join(8_000)
        shader.end()
    }

    fun say(text: String) { note = text; noteUntil = System.nanoTime() + 2_000_000_000L + text.length * 50_000_000L }
    fun clearNote() { if (note != null && System.nanoTime() > noteUntil) note = null; popups.tick() }

    fun setRoom(width: Int, height: Int) { emulator.room = WideSize(width, height) }

    // ---- the pack's permission

    private fun askConsent() {
        if (pack == null || !pack.canWriteMemory) return
        fun answer(yes: Boolean, keep: Boolean = true) {
            if (keep) consents.edit().putString(consentKey, if (yes) "yes" else "no").apply()
            emulator.answerConsent(yes)
            close()
        }
        open(MenuPage("Let this pack change the game?", listOf("Allow" to { answer(true) }, "Don't allow" to { answer(false) }), focus = 1,
            back = { answer(false, keep = false) },
            text = "${pack.name} wants to change ${game.title}'s memory when you tap it, for example to equip an item. A bad change can crash the game " +
                "or spoil your save. A save state is made first: Load state, Before pack changes takes you back. Your answer is kept for this pack and game."))
    }

    private fun setWide(mode: WideMode) {
        emulator.wideMode = mode
        emulator.settings.put("wide_mode", mode.name)
        emulator.requestSnapshot()
    }

    // ---- the menu

    fun open(page: MenuPage?) {
        if (page == null) return close()
        if (menu == null) padSpent = pad.pressed or (if (console.hasStick) 0 else pad.leftAsPad)
        menu = page
        capture = null
        emulator.paused = true
        held.clear()
        publish()
    }

    fun close() {
        padSpent = padSpent or pad.pressed
        menu = null
        capture = null
        emulator.paused = false
        publish()
    }

    /** Closes the player. */
    var onQuit = {}

    fun openMain(): Unit = open(MenuPage(title, buildList {
        add("Resume" to ::close)
        if (hasPack) add((if (companionShown) "Game only" else "Show companion") to ::toggleCompanion)
        if (!emulator.hardcore) {
            add("Save state" to ::openSave)
            add("Load state" to ::openLoad)
        }
        if (isDs) add("DS screens: ${dsLayout.label.lowercase()}" to ::openScreens)
        if (hasPack) add("Companion: ${place.label.lowercase()}" to ::openPlace)
        when (console) {
            Console.NDS -> add("DS picture" to { DsSettings.showMenu(context, ::openMain) })
            Console.PSX -> add("PS1 picture and emulator" to { PsxSettings.showMenu(context, ::openMain) })
            Console.N64 -> add("N64 graphics" to { N64Settings.showMenu(context, ::openMain) })
            Console.PSP -> add("PSP picture and performance" to { PspSettings.showMenu(context, ::openMain) })
            else -> Unit
        }
        add("Shader: ${Shaders.of(console).displayName}" to { ShaderMenu(console, ::open, ::openMain, ::say) { shader.choose(it) }.show() })
        if (console == Console.N64 && !emulator.hardcore) add("60 fps" to ::openSixty)
        if (console == Console.PSX && NativeCore.discCount() > 1) add("Swap disc" to ::openDiscs)
        if (!emulator.hardcore) {
            add("Speed and rewind" to { openSpeed() })
            add("Cheats" to { CheatsMenu(game, emulator.cheatStore, emulator.cheats, ::open, ::say, ::openMain).show() })
        }
        add("RetroAchievements" to ::openAchievements)
        add("Keys and buttons" to { openControls() })
        add((if (fullscreen) "Leave full screen" else "Full screen") to { fullscreen = !fullscreen; close() })
        add("Restart game" to { emulator.restart(); close() })
        add("Quit" to { onQuit() })
    }, back = ::close))


    private fun openSave(): Unit = open(MenuPage("Save state", (1..SLOTS).map { slot -> slotLabel("Slot $slot", "$slot") to { save(slot) } }, back = ::openMain))

    private fun openLoad(): Unit = open(MenuPage("Load state", (1..SLOTS).map { slot -> slotLabel("Slot $slot", "$slot") to { load("$slot", "slot $slot") } } +
        listOf(Emulator.UNDO_LOAD to "Undo the last load", Emulator.BEFORE_PACK to "Before pack changes")
            .filter { emulator.stateTime(it.first) > 0 }.map { (slot, label) -> slotLabel(label, slot) to { load(slot, label.lowercase()) } } +
        listOfNotNull(lastSaved?.takeIf { emulator.stateTime(Emulator.UNDO_SAVE) > 0 }?.let { slot ->
            "Undo the last save (slot $slot)" to { emulator.undoSave("$slot"); say("Slot $slot is as it was before."); close() }
        }), back = ::openMain))

    private fun openScreens(): Unit = open(MenuPage("DS screens", DsLayout.entries.map { it.label to {
        dsLayout = it
        prefs.edit().putString("ds_layout", it.name).apply()
        close()
    } }, dsLayout.ordinal, ::openMain))

    private fun openPlace(): Unit = open(MenuPage("Companion", CompanionPlace.entries.map { it.label to { choose(it) } }, place.ordinal, ::openMain))

    private fun openDiscs(): Unit = open(MenuPage("Swap disc", (0 until NativeCore.discCount()).map { i ->
        (NativeCore.discLabel(i) ?: "Disc ${i + 1}") to { emulator.setDisc(i) { ok -> SwingUtilities.invokeLater { say(if (ok) "Disc ${i + 1} is in." else "That disc couldn't be put in.") } }; close() }
    }, NativeCore.discIndex(), ::openMain))

    private fun openSpeed(row: Int = 0) {
        val rewind = RewindSettings.load(context)
        fun rewind(next: RewindSettings, at: Int) { RewindSettings.save(context, next); say("Applies when the game starts again."); openSpeed(at) }
        open(MenuPage("Speed and rewind", listOf(
            "Game speed: ${GameSpeed.label(GameSpeed.get(context))}" to {
                pickOne("Game speed", GameSpeed.SPEEDS, GameSpeed.get(context), GameSpeed::label) { GameSpeed.set(context, it); emulator.speed = it / 100.0; openSpeed() }
            },
            "Fast-forward: ${FastForwardSpeed.get(context)}x" to {
                pickOne("Fast-forward", FastForwardSpeed.SPEEDS, FastForwardSpeed.get(context), { "${it}x" }) { FastForwardSpeed.set(context, it); emulator.fastForwardSpeed = it; openSpeed(1) }
            },
            "Rewind: ${if (rewind.enabled) "on" else "off"}" to { rewind(rewind.copy(enabled = !rewind.enabled), 2) },
            "Rewind memory: ${rewind.bufferMb} MB" to {
                pickOne("Rewind memory", RewindSettings.BUFFER_SIZES, rewind.bufferMb, { "$it MB" }) { rewind(rewind.copy(bufferMb = it), 3) }
            },
        ), row, ::openMain))
    }

    private fun <T> pickOne(title: String, choices: List<T>, now: T, label: (T) -> String, picked: (T) -> Unit) =
        open(MenuPage(title, choices.map { label(it) to { picked(it) } }, choices.indexOf(now), { openSpeed() }))

    private fun openSixty() {
        val cheat = emulator.cheatStore.load().cheats.firstOrNull(SixtyFps::isCheat)
        when {
            emulator.isOcarina -> {
                val now = SixtyFps.ocarina(context)
                open(MenuPage("60 fps", listOf(0 to "Off (20, as on the N64)", 30 to "30 fps", 60 to "60 fps").map { (fps, label) -> label to {
                    SixtyFps.saveOcarina(context, game.crc32, fps)
                    emulator.setOcarina(fps)
                    say(if (fps == 60 && !emulator.fastProcessor) "60 fps starts when the game starts again; 30 until then." else label)
                    close()
                } }, listOf(0, 30, 60).indexOf(now), ::openMain))
            }
            cheat != null -> {
                val next = emulator.cheatStore.load().toggle(cheat.id)
                emulator.cheatStore.save(next)
                emulator.cheats.request(next.active())
                say("${cheat.description}: ${if (cheat.enabled) "off" else "on"}")
                close()
            }
            else -> {
                emulator.toggleSixtyFps { mode -> SwingUtilities.invokeLater {
                    say(when {
                        mode == SixtyFps.NONE -> "This game has no 60 fps patch or cheat."
                        SixtyFps.isOn(mode) -> "60 fps is on"
                        else -> "60 fps is off"
                    })
                } }
                close()
            }
        }
    }

    private fun openAchievements() {
        if (!RetroAchievements.isLoggedIn) return open(signInPage(::open, ::openMain) { openMain() })
        RetroAchievements.achievements { sets, summary ->
            if (menu == null) return@achievements
            val rows = sets?.sets.orEmpty().flatMap { set ->
                (set.almostThere + set.locked + set.earned).map { a ->
                    val state = if (a.unlocked) "GOT IT  " else ""
                    val progress = a.progress.takeIf { it.isNotBlank() && !a.unlocked }?.let { "  ($it)" }.orEmpty()
                    "$state${a.title} · ${a.points}$progress\n${a.description}" to { }
                }
            }
            open(MenuPage("RetroAchievements", rows.ifEmpty { listOf("Back" to ::openMain) }, back = ::openMain, text = summary))
        }
    }

    private fun openControls(row: Int = 0) {
        val rows = controls.inputs.mapIndexed { i, input -> "${input.label}: ${controls.describe(input)}" to { openCapture(input, i) } }
        open(MenuPage("Keys and buttons", rows + ("Back to how it was" to { controls.reset(); openControls() }), row, ::openMain,
            "Pick one, then press the key or controller button for it. Kept for ${console.label} games."))
    }

    private fun openCapture(input: Input, row: Int) {
        open(MenuPage(input.label, listOf("Leave it without one" to { controls.clear(input); openControls(row) }, "Cancel" to { openControls(row) }),
            back = { openControls(row) }, text = "Press a key or a controller button."))
        // The press that picked it is not the answer.
        capture = { key, button ->
            if (key != null) controls.setKey(input, key)
            if (button != null) controls.setPad(input, button)
            openControls(row)
        }
    }

    fun choose(next: CompanionPlace) {
        place = next
        shownByHand = null
        prefs.edit().putString("companion_place", next.name).apply()
        close()
    }

    private var lastSaved: Int? = null

    private fun save(slot: Int) {
        emulator.saveState("$slot") { ok -> SwingUtilities.invokeLater { say(if (ok) "Saved to slot $slot" else "Couldn't save"); if (ok) lastSaved = slot } }
        close()
    }

    private fun load(slot: String, name: String) {
        emulator.loadState(slot) { ok -> SwingUtilities.invokeLater { say(if (ok) "Loaded $name" else "There is nothing in $name") } }
        close()
    }

    private fun slotLabel(name: String, slot: String): String = emulator.stateTime(slot).takeIf { it > 0 }
        ?.let { "$name   " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it)) } ?: "$name   empty"

    // ---- keys, buttons, sticks and the stylus

    /**
     * True when the key was the game's or the player's, false to let a text field have it. Keys come from the
     * windows themselves (see play()): Compose stops passing them on once a click on the companion clears its focus.
     */
    fun onKey(event: KeyEvent): Boolean {
        if (typing && menu == null) return false
        val down = when (event.id) {
            KeyEvent.KEY_PRESSED -> true
            KeyEvent.KEY_RELEASED -> false
            else -> return false
        }
        val code = event.keyCode
        // A held key repeats its press: everything but moving through a menu takes the first only.
        val first = down && heldKeys.add(code)
        if (!down) heldKeys.remove(code)
        val page = menu
        if (page != null) {
            val waiting = capture
            if (waiting != null && first && code != KeyEvent.VK_ESCAPE) { waiting(code, null); return true }
            when (code) {
                KeyEvent.VK_UP -> if (down) page.move(-1)
                KeyEvent.VK_DOWN -> if (down) page.move(1)
                KeyEvent.VK_PAGE_UP -> if (down) page.row = (page.row - 8).coerceAtLeast(0)
                KeyEvent.VK_PAGE_DOWN -> if (down) page.row = (page.row + 8).coerceAtMost(page.rows.size - 1)
                KeyEvent.VK_ENTER -> if (first) page.pick()
                KeyEvent.VK_ESCAPE -> if (first) page.back()
                else -> return page.fields.isEmpty()
            }
            return true
        }
        if (code == KeyEvent.VK_F11) { if (first) fullscreen = !fullscreen; return true }
        val input = controls.forKey(code) ?: return false
        if (first) { if (!act(input)) held += input } else if (!down) held -= input
        publish()
        return true
    }

    /** What an input does once when pressed; false for the ones that count while held. */
    private fun act(input: Input): Boolean {
        when (input) {
            Input.MENU -> openMain()
            Input.COMPANION -> toggleCompanion()
            Input.SAVE -> if (emulator.hardcore) say("No save states in hardcore mode.") else save(1)
            Input.LOAD -> if (emulator.hardcore) say("No save states in hardcore mode.") else load("1", "slot 1")
            else -> return false
        }
        return true
    }

    /** With a stick of its own the console gets the left stick as one; the others get it as the D-pad. */
    private fun pressed(state: Pad.State) = if (console.hasStick && menu == null) state.pressed else state.pressed or state.leftAsPad

    private fun onPad(state: Pad.State) {
        val before = pressed(pad)
        pad = state
        val now = pressed(state)
        val new = now and before.inv()
        padSpent = padSpent and now
        val page = menu
        if (!away && new != 0) {
            val waiting = capture
            if (waiting != null) {
                padSpent = padSpent or now
                waiting(null, Integer.lowestOneBit(new))
            } else if (page != null) {
                padSpent = padSpent or now
                when {
                    new and Pad.UP != 0 -> page.move(-1)
                    new and Pad.DOWN != 0 -> page.move(1)
                    new and Pad.LEFT_BUTTON != 0 -> page.row = (page.row - 8).coerceAtLeast(0)
                    new and Pad.RIGHT_BUTTON != 0 -> page.row = (page.row + 8).coerceAtMost(page.rows.size - 1)
                    new and Pad.A != 0 -> page.pick()
                    new and Pad.B != 0 -> page.back()
                    new and Pad.START != 0 || controls.forPad(new).any { it == Input.MENU } -> close()
                }
            } else controls.forPad(new).forEach { act(it) }
        }
        publish()
    }

    /** Hands the emulator everything held now. */
    private fun publish() {
        val playing = !away && menu == null
        val inputs = if (playing) held + controls.forPad(pressed(pad) and padSpent.inv()) else emptySet()
        emulator.keys = inputs.fold(0) { bits, input -> bits or input.bit }
        emulator.fastForward = Input.FAST_FORWARD in inputs
        emulator.rewind = Input.REWIND in inputs
        if (!console.hasStick || NativeLibs.loaded == null) return
        var x = inputs.filter { it.stick == 0 }.sumOf { it.x.toDouble() }.toFloat()
        var y = inputs.filter { it.stick == 0 }.sumOf { it.y.toDouble() }.toFloat()
        if (x != 0f && y != 0f) { x *= 0.7071f; y *= 0.7071f }
        if (playing && x == 0f && y == 0f) { x = pad.sticks[0]; y = pad.sticks[1] }
        NativeCore.setAnalog(0, x, y)
        // The C buttons.
        if (console == Console.N64) NativeCore.setAnalog(1, if (playing) pad.sticks[2] else 0f, if (playing) pad.sticks[3] else 0f)
    }

    /** The stylus on the DS's bottom screen, in its own pixels. */
    fun touch(x: Int, y: Int, down: Boolean) { if (NativeLibs.loaded == Console.NDS) NativeCore.setTouch(x.coerceIn(0, 255), y.coerceIn(0, 191), down) }

    private companion object { const val SLOTS = 9 }
}
