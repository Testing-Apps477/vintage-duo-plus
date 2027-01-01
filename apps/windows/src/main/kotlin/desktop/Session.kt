package desktop

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.khumam.gbaduo.achievements.RetroAchievements
import com.khumam.gbaduo.companion.CompanionController
import com.khumam.gbaduo.companion.CompanionMode
import com.khumam.gbaduo.companion.CompanionSettings
import com.khumam.gbaduo.companion.PackFingerprint
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.companion.WideControl
import com.khumam.gbaduo.companion.WideMode
import com.khumam.gbaduo.companion.WritePermission
import com.khumam.gbaduo.companion.WritePermissionControl
import com.khumam.gbaduo.disc.PsxSettings
import com.khumam.gbaduo.ds.DsSettings
import com.khumam.gbaduo.emu.AspectRatio
import com.khumam.gbaduo.emu.AspectSettings
import com.khumam.gbaduo.emu.ColorSettings
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.EmuThread.WriteAccess
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.emu.NativeLibs
import com.khumam.gbaduo.emu.PerfMeter
import com.khumam.gbaduo.emu.PerfOverlay
import com.khumam.gbaduo.emu.PerfOverlaySettings
import com.khumam.gbaduo.emu.RewindSettings
import com.khumam.gbaduo.emu.RewindShot
import com.khumam.gbaduo.emu.ScaleSettings
import com.khumam.gbaduo.emu.ShaderChoice
import com.khumam.gbaduo.emu.TiltShiftSettings
import com.khumam.gbaduo.emu.WideSize
import com.khumam.gbaduo.n64.N64Settings
import com.khumam.gbaduo.n64.SixtyFps
import com.khumam.gbaduo.player.AutoState
import com.khumam.gbaduo.player.FastForwardSpeed
import com.khumam.gbaduo.player.GameSpeed
import com.khumam.gbaduo.player.PixelMenuDialog
import com.khumam.gbaduo.player.QuickMenuItem
import com.khumam.gbaduo.player.QuickMenuItems
import com.khumam.gbaduo.psp.PspSettings
import java.awt.event.KeyEvent
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlinx.coroutines.delay

/** Where the companion goes. */
enum class CompanionPlace(val label: String) {
    /** As on the phone: below the game on a tall screen, only the game on a wide one. */
    AUTO("Follow the screen"),
    BESIDE("Beside the game"), BELOW("Below the game"), WINDOW("In its own window")
}

/** Which of the DS's screens are shown. */
enum class DsLayout(val label: String) { BOTH("Both"), TOP("Top only"), BOTTOM("Bottom only") }

/** A running game: what its windows show and what their keys do. UI thread, except where the emulator calls back. */
class Session(val game: Game, first: PackManifest?, val window: KeptWindow) {
    /** The companion pack or guide that is used. */
    private var pack by mutableStateOf(first)
    /** The pack, when it is a guide: over the game, or on a display of its own. */
    var guide by mutableStateOf<Guide?>(null)
        private set
    val second = SecondDisplay()
    private val context = AppFiles.context
    private val prefs = context.getSharedPreferences("player", Context.MODE_PRIVATE)
    private val console = game.platform.console
    val isDs = console == Console.NDS

    val title get() = game.title
    val hasPack get() = pack != null
    val controller = CompanionController(context, game.title, game.gameCode, game.crc32)
    /** For the controller that is played with. */
    private var controls = Controls(console)

    var frame by mutableStateOf<Frame?>(null)
        private set
    private val newest = AtomicReference<Frame?>()
    /** For what moves over the game. */
    val clock = PictureClock()
    private val shown = ArrayDeque<Frame>()

    var menu by mutableStateOf<MenuPage?>(null)
        private set
    var note by mutableStateOf<String?>(null)
        private set
    private var noteUntil = 0L
    val popups = AchievementPopups()

    var fullscreen by window::fullscreen
    var place by mutableStateOf(savedPlace())
        private set
    val companionMode = CompanionSettings.mode(context)

    // How the picture is drawn: the settings, which the menu changes too.
    var color by mutableStateOf(ColorSettings.default(context))
        private set
    var aspect by mutableStateOf(AspectRatio.forConsole(AspectSettings.default(context), console))
        private set
    var integer by mutableStateOf(ScaleSettings.integer(context))
        private set
    var tilt by mutableStateOf(TiltShiftSettings.default(context))
        private set
    private var overlay = PerfOverlaySettings.default(context)
    private val meter = PerfMeter()
    /** The performance overlay's line. */
    var performance by mutableStateOf<String?>(null)
        private set

    private fun readPicture() {
        color = ColorSettings.default(context)
        aspect = AspectRatio.forConsole(AspectSettings.default(context), console)
        integer = ScaleSettings.integer(context)
        tilt = TiltShiftSettings.default(context)
        overlay = PerfOverlaySettings.default(context)
        meter.reset()
        performance = null
    }

    private val rewindSettings = RewindSettings.load(context)
    /** The rewind screen, while it is open. */
    var rewinding by mutableStateOf<RewindChoice?>(null)
        private set
    var dsLayout by mutableStateOf(DsLayout.entries.firstOrNull { it.name == prefs.getString("ds_layout", null) } ?: DsLayout.BOTH)
        private set
    /** The window is taller than wide. */
    var tall by mutableStateOf(false)
        private set
    /** Set when the player hid or showed the companion by hand; until the window changes shape. */
    private var shownByHand by mutableStateOf<Boolean?>(null)
    /** The DS has two screens of its own to fill a tall window with, so its companion waits to be asked for. */
    val companionShown get() = guide?.shown ?: hasPack && (second.display != null || (shownByHand ?: (companionMode != CompanionMode.OFF && (place != CompanionPlace.AUTO || (tall && !isDs)))))
    /** Where the companion's own two buttons put it, until the window changes shape or another place is chosen in the menu. */
    private var placedByHand by mutableStateOf<CompanionPlace?>(null)
    /** Where the companion is now; null while it isn't shown. */
    val arrangement: CompanionPlace? get() = if (!companionShown || guide != null || second.display != null) null else when (val at = placedByHand ?: place) {
        CompanionPlace.AUTO -> if (tall) CompanionPlace.BELOW else CompanionPlace.BESIDE
        else -> at
    }
    /** The companion is in the game's window, so a picture wider than the console's own would leave too little for both. */
    val companionTakesRoom get() = arrangement == CompanionPlace.BESIDE || arrangement == CompanionPlace.BELOW
    /** Only the game on a tall window: drawn sideways, the way to fill a tablet that is turned while it streams. */
    val sideways get() = hasPack && guide == null && tall && !companionShown && !isDs

    fun shaped(isTall: Boolean) { if (isTall != tall) { tall = isTall; shownByHand = null; placedByHand = null } }
    fun toggleCompanion() {
        val guide = guide
        if (guide != null) guide.show(!guide.shown) else if (hasPack) shownByHand = !companionShown else sayNoPack()
        followDisplay()
        close()
    }
    /** Puts the companion [at] that side, or away when it is there already. A guide has no sides: it turns to the next page, or marker. */
    private fun toggleCompanion(at: CompanionPlace) {
        if (!hasPack) return sayNoPack()
        val guide = guide
        if (guide != null) {
            if (guide.shown) emulator.call(if (at == CompanionPlace.BELOW) "guideNext" else "guideMore", emptyList()) else { guide.show(true); followDisplay() }
            return
        }
        if (second.display != null) return say("The companion is on the second display.")
        val there = arrangement == at
        shownByHand = !there
        if (!there) placedByHand = at
    }

    /** Moves the companion or guide to the second display when one came, and back when it went. */
    private fun followDisplay() {
        if (second.follow(display(), guide?.shown ?: (hasPack && companionMode != CompanionMode.OFF && shownByHand != false))) {
            // The display is gone: what was on it is beside or over the game now, also on a wide screen, where a companion waits to be asked for.
            if (second.on && second.display == null && shownByHand == null) shownByHand = true
            guide?.publish()
        }
    }
    fun useDisplay(on: Boolean, name: String? = null) {
        second.use(on, name)
        if (on) { shownByHand = null; guide?.show(true) }
        followDisplay()
    }

    /** Takes another of the game's packs while it runs, and from now on. */
    private fun usePack(next: PackManifest) {
        if (next.id == pack?.id) return
        Packs.choose(game, next.id)
        guide?.end()
        guide = null
        pack = next
        emulator.usePack(next)
        attach()
        // On a wide screen a companion waits to be asked for, and it just was.
        shownByHand = true
        placedByHand = null
        guide?.show(true)
        followDisplay()
    }

    private fun sayNoPack() = say("This game has no companion pack.")

    private var typing = false
    private val held = LinkedHashSet<Input>()
    private val heldKeys = HashSet<Int>()

    /** Another program is in front: it has the keyboard and the controller. */
    var away = false
        set(value) {
            field = value
            Pad.wanted = !value
            if (value) { held.clear(); heldKeys.clear(); pointer = null }
            publish()
        }

    private var pad = Pad.NOTHING
    private var device: Pad.Device? = null
    private val repeat = PadRepeat { onPress(it) }
    /** The controller moves the mouse, for the companion and the DS's lower screen. */
    private var pointer: Pointer? = null
        set(value) { field?.end(); field = value }
    private val presses = PadPresses(::tap)
    /** The hotkey button's own job in the game, for a moment after it was let go of. */
    private var tapped = 0
    private val untap = Timer(60) { tapped = 0; publish() }.apply { isRepeats = false }
    /** Fast-forward was turned on by a press; the menu ends it. */
    private var fastForwarding = false
    /** Buttons that did something in the menu: not the game's until they are let go. */
    private var padSpent = 0
    /** Waiting for the key or button to put an input on. */
    private var capture: ((key: Int?, button: Int?) -> Unit)? = null

    private val consents by lazy { context.getSharedPreferences("pack_writes", Context.MODE_PRIVATE) }
    /** For this pack as it is now, in this game: an updated pack asks again. */
    private fun consentKey(pack: PackManifest) = "%s %08x %s".format(pack.id, game.crc32, PackFingerprint.of(File(AppFiles.packsDir, pack.id)))

    /** Any thread: the emulator's, or the shader's. */
    private fun present(next: Frame) {
        newest.getAndSet(next)?.close() ?: SwingUtilities.invokeLater {
            newest.getAndSet(null)?.let { fresh ->
                frame = fresh
                clock.tick()
                // What was drawn just now may still be on its way to the screen.
                shown += fresh
                if (shown.size > 4) shown.removeFirst().close()
            }
        }
    }

    private val shader = Shader(::present) { SwingUtilities.invokeLater { say(it) } }
    /** Set by the window: how big one screen of the game is drawn, for the shader to draw it that size. */
    fun setDrawn(width: Int, height: Int) = shader.setSize(width, height)

    fun drawn(frame: Frame) = emulator.drawn(frame)

    /** The emulation thread. */
    private val emulator = Emulator(
        game, first,
        onFrame = { next -> if (!shader.takes(next)) present(next) },
        onSnapshot = { SwingUtilities.invokeLater { guide?.update(it) ?: controller.update(it) } },
        onActionResult = { SwingUtilities.invokeLater { guide?.apply(it) ?: controller.applyScriptResult(it) } },
        onConsentNeeded = { SwingUtilities.invokeLater { askConsent() } },
        onFailed = { why -> SwingUtilities.invokeLater {
            open(MenuPage(title, listOf("Close" to { onQuit() }), back = { onQuit() }, text = why))
        } },
    )

    /** Shows [pack], and says what it may do. */
    private fun attach() {
        val pack = pack ?: return
        guide = GuideSpec.of(pack.id)?.let { spec ->
            runCatching { Guide(pack, spec, second, { emulator.setUi(it) }, { name, args -> emulator.call(name, args) }) }.onFailure { System.err.println("${pack.id}: $it") }.getOrNull()
        }
        guide?.start() ?: controller.showPack(pack, File(AppFiles.packsDir, pack.id))
        val answer = if (pack.canWriteMemory) consents.getString(consentKey(pack), null) else null
        emulator.writePermission = when {
            !pack.canWriteMemory -> WritePermission.NONE
            emulator.hardcore || !CompanionSettings.allowWrites(context) -> WritePermission.OFF
            answer == "yes" -> WritePermission.ALLOWED
            answer == "no" -> WritePermission.DENIED
            else -> WritePermission.ASK
        }
        emulator.writeAccess = when (emulator.writePermission) {
            WritePermission.ALLOWED -> WriteAccess.ALLOWED
            WritePermission.ASK -> WriteAccess.ASK
            else -> WriteAccess.NONE
        }
    }

    init {
        controller.onUiChange = emulator::setUi
        controller.onScriptCall = { name, args ->
            when {
                WideControl.handles(name) -> setWide(WideControl.next(emulator.wideMode, args))
                WritePermissionControl.handles(name) -> SwingUtilities.invokeLater {
                    when {
                        emulator.hardcore -> say("Packs can't change games in hardcore mode.")
                        !CompanionSettings.allowWrites(context) -> say("Settings keep packs from changing games.")
                        else -> askConsent()
                    }
                }
                else -> emulator.call(name, args)
            }
        }
        controller.onTextFocus = { typing = it; if (it) { held.clear(); publish() } }
        attach()
        emulator.wideMode = WideMode.entries.firstOrNull { it.name == emulator.settings.getString("wide_mode") } ?: WideMode.WIDE
        PixelMenuDialog.open = ::open
        Menus.open = ::open
        Menus.current = { menu }
        Toast.show = ::say
    }

    private fun chooseShader(choice: ShaderChoice) {
        emulator.shaded = choice is ShaderChoice.Library
        shader.choose(choice)
    }

    fun start() {
        chooseShader(Shaders.of(console))
        RetroAchievements.init(context)
        RetroAchievements.addGameListener(popups)
        RetroAchievements.addStateListener(popups::onState)
        emulator.start()
        clock.start()
        Pad.watch(::onDevice, ::onPad)
    }

    /** Stops the game and waits for its save to be written. */
    fun end() {
        countTime()
        clock.stop()
        if (AutoState.save(context)) emulator.lastPicture = picture()
        emulator.ending = true
        emulator.join(8_000)
        shader.end()
    }

    /** The slot picture above [note]. */
    var notePicture by mutableStateOf<SlotPicture?>(null)
        private set
    fun say(text: String) = say(text, null)
    private fun say(text: String, picture: SlotPicture?) { note = text; notePicture = picture; noteUntil = System.nanoTime() + 2_000_000_000L + text.length * 50_000_000L }

    private var countedAt = System.nanoTime()
    /** The game's play time, this session included. */
    val played: Long get() = PlayTime.of(game) + (System.nanoTime() - countedAt) / 1_000_000
    private fun countTime() {
        val now = System.nanoTime()
        // Asleep in between, a PC wasn't playing.
        PlayTime.add(game, ((now - countedAt) / 1_000_000).coerceAtMost(120_000))
        countedAt = now
    }

    /** The display the game's window is on. */
    var display: () -> java.awt.GraphicsDevice? = { null }
    private var ticks = 0
    /** Twice a second. */
    fun tick() {
        if (System.nanoTime() - countedAt > 60_000_000_000) countTime()
        if (note != null && System.nanoTime() > noteUntil) note = null
        popups.tick()
        followDisplay()
        if (overlay != PerfOverlay.OFF && ++ticks % 2 == 0) {
            val cpu = ProcessHandle.current().info().totalCpuDuration().map { it.toMillis() }.orElse(0L)
            performance = meter.sample(System.nanoTime(), emulator.framesRun, cpu, overlay)
        }
    }

    // ---- widescreen (N64 and PS1)

    /** The player's choice for this game: widescreen, which is on unless turned off, or only the shape for an N64 game without a code. */
    private var wideCode by mutableStateOf(emulator.settings.getString("widescreen") != "off")
    private var wideShape by mutableStateOf(emulator.settings.getString("widescreen_shape") == "on")
    /** Whether the game should draw 16:9. While the companion takes room, it is 4:3. */
    val wide get() = if (emulator.hasWidescreen) wideCode && !companionTakesRoom else wideShape && console == Console.N64
    /** Whether the picture is shown at 16:9. A PS1 picture says so itself ([Frame.wide]), as it changes with the scene. */
    var wideShown by mutableStateOf(false)
        private set

    suspend fun applyWide() {
        val next = wide
        emulator.widescreen = next
        if (console == Console.PSX) return
        // The game's next pictures are already on their way in the old shape: 10 frames of them in Ocarina of Time, fewer in faster
        // games. It has yet to draw the last few, so their hearts and text can still change with them.
        val from = emulator.framesRun
        while (emulator.hasWidescreen && emulator.framesRun < from + 4) delay(4)
        emulator.wideFlat = next
        while (emulator.hasWidescreen && emulator.framesRun < from + 10) delay(4)
        wideShown = next
    }

    private fun toggleWideCode() {
        wideCode = !wideCode
        emulator.settings.put("widescreen", if (wideCode) "on" else "off")
        say(when {
            !wideCode -> "Widescreen is off."
            wide -> if (console == Console.PSX) "Widescreen is on, and shows in 3D scenes." else "Widescreen is on."
            else -> "Widescreen is on, and shows when the companion is put away."
        })
        close()
    }

    private fun openWideShape(): Unit = open(MenuPage("Widescreen", listOf(false to "4:3, as on the N64", true to "16:9").map { (on, label) -> label to {
        wideShape = on
        emulator.settings.put("widescreen_shape", if (on) "on" else "off")
        close()
    } }, if (wideShape) 1 else 0, ::openMain,
        if (emulator.hardcore) "Widescreen codes are cheats, so hardcore mode leaves them out. If the game has widescreen in its own options, turn it on there and pick 16:9 here."
        else "There is no widescreen code for this game. If it has widescreen in its own options, or you use a widescreen cheat, turn that on first and then pick 16:9 here."))

    fun setRoom(width: Int, height: Int) { emulator.room = WideSize(width, height) }

    // ---- the pack's permission

    private fun askConsent() {
        val pack = pack ?: return
        if (!pack.canWriteMemory) return
        fun answer(yes: Boolean, keep: Boolean = true) {
            if (keep) consents.edit().putString(consentKey(pack), if (yes) "yes" else "no").apply()
            emulator.answerConsent(yes)
            close()
        }
        open(MenuPage("Let this pack change the game?", listOf("Allow" to { answer(true) }, "Don't allow" to { answer(false) }), focus = 1,
            back = { answer(false, keep = false) },
            text = "${pack.name} wants to change ${game.title}'s memory when you tap it, for example to equip an item. A bad change can crash the game " +
                "or spoil your save. A save state is made first: Load state, Before pack changes takes you back. Your answer is kept for this pack and game."))
    }

    // ---- Wide view (GBA, SNES and NES)

    private fun setWide(mode: WideMode) {
        emulator.wideMode = mode
        emulator.settings.put("wide_mode", mode.name)
        emulator.requestSnapshot()
        if (mode != WideMode.OFF && companionTakesRoom) say("Wide view is on, and shows when the companion is put away.")
    }

    /** Wide view is for the game alone on the screen. */
    fun fitWideView() { emulator.wideFits = !companionTakesRoom }

    private fun openWideView() {
        val modes = listOf(WideMode.OFF to "Off", WideMode.WIDE to "On") + if (console == Console.GBA) listOf(WideMode.EXTRA to "On, and zoomed out") else emptyList()
        open(MenuPage("Wide view", modes.map { (mode, label) -> label to { close(); setWide(mode) } }, modes.indexOfFirst { it.first == emulator.wideMode }.coerceAtLeast(0), ::openMain,
            "Shows more of the game's world on both sides, without stretching. It is off while the companion is beside or below the game."))
    }

    // ---- the menu

    fun open(page: MenuPage?) {
        if (page == null) return close()
        if (menu == null) padSpent = pad.pressed or (if (console.hasStick) 0 else pad.leftAsPad)
        menu = page
        pointer = null
        presses.forget()
        repeat.stop()
        capture = null
        emulator.paused = true
        held.clear()
        publish()
    }

    fun close() {
        // A hotkey that did its job without a menu leaves what is held to the game, and the hotkey button to the next one.
        if (menu != null) padSpent = padSpent or pad.pressed
        menu = null
        repeat.stop()
        capture = null
        emulator.paused = false
        publish()
    }

    /** Closes the player. */
    var onQuit = {}

    fun openMain(): Unit = open(MenuPage(title, buildList {
        fun show(item: QuickMenuItem) = QuickMenuItems.shown(context, console, item)
        val free = !emulator.hardcore
        add("Resume" to ::close)
        val guide = guide
        if (hasPack && show(QuickMenuItem.COMPANION)) {
            val choices = Packs.matching(game)
            if (choices.size > 1) add("Companion or guide: ${if (guide != null) "guide" else "companion"}" to { openPacks(choices) })
        }
        if (hasPack && show(QuickMenuItem.SECOND_DISPLAY)) add("Second display: ${secondState()}" to { openSecondDisplay(::openMain) })
        if (guide != null && show(QuickMenuItem.COMPANION)) add("Guide: ${if (!guide.shown) "hidden" else if (second.display != null) "on the second display" else guide.place.label.lowercase()}" to { openGuide(guide) })
        else if (hasPack && show(QuickMenuItem.COMPANION)) {
            add((if (companionShown) "Game only" else "Show companion") to ::toggleCompanion)
            add("Companion: ${(placedByHand ?: place).label.lowercase()}" to ::openPlace)
        }
        if (device != null && (companionShown || isDs) && show(QuickMenuItem.POINT)) add("Point with the controller" to ::point)
        if (free && show(QuickMenuItem.SAVE_STATE)) add("Save state" to ::openSave)
        if (free && show(QuickMenuItem.LOAD_STATE)) add("Load state" to ::openLoad)
        // Only while there is something to undo.
        if (free && emulator.canUndoSave && show(QuickMenuItem.UNDO_SAVE)) add("Undo save state" to ::undoSave)
        if (free && emulator.canUndoLoad && show(QuickMenuItem.UNDO_LOAD)) add("Undo load state" to ::undoLoad)
        if (show(QuickMenuItem.TRANSFER)) add("Transfer saves" to { transfer.show() })
        if (free && rewindSettings.enabled && rewindSettings.screen && show(QuickMenuItem.REWIND)) add("Rewind" to { close(); openRewind() })
        if (isDs && show(QuickMenuItem.SCREEN_LAYOUT)) add("DS screens: ${dsLayout.label.lowercase()}" to ::openScreens)
        if (show(QuickMenuItem.PERFORMANCE)) when (console) {
            Console.NDS -> add(performanceRow(console) to { DsSettings.showMenu(context, ::openMain) })
            Console.PSX -> add(performanceRow(console) to { PsxSettings.showMenu(context, ::openMain) })
            Console.N64 -> add(performanceRow(console) to { N64Settings.showMenu(context, ::openMain) })
            Console.PSP -> add(performanceRow(console) to { PspSettings.showMenu(context, ::openMain) })
            else -> Unit
        }
        if (show(QuickMenuItem.PICTURE)) add("Picture and shader" to { openPicture() })
        if (show(QuickMenuItem.WIDESCREEN)) {
            if (emulator.hasWidescreen) add("Widescreen: ${if (wideCode) "on" else "off"}" to ::toggleWideCode)
            else if (console == Console.N64) add("Widescreen: ${if (wideShape) "16:9" else "off"}" to ::openWideShape)
        }
        if (emulator.canWiden && show(QuickMenuItem.WIDE_VIEW)) add("Wide view: ${if (emulator.wideMode == WideMode.OFF) "off" else "on"}" to ::openWideView)
        if (console == Console.N64 && free && show(QuickMenuItem.SIXTY_FPS)) add("60 fps" to ::openSixty)
        if (console == Console.PSX && show(QuickMenuItem.SWAP_DISC) && NativeCore.discCount() > 1) add("Swap disc" to ::openDiscs)
        if (free && (show(QuickMenuItem.GAME_SPEED) || show(QuickMenuItem.FF_SPEED))) add("Speed and rewind" to { openSpeed() })
        if (free && show(QuickMenuItem.CHEATS)) add("Cheats" to { openCheats(::openMain) })
        if (show(QuickMenuItem.ACHIEVEMENTS)) add("RetroAchievements" to { openAchievements(::openMain) })
        if (RetroAchievements.isLoggedIn && show(QuickMenuItem.ACHIEVEMENT_RULES)) add("Export achievement rules" to ::exportRules)
        if (show(QuickMenuItem.CONTROLS)) add("Controller and hotkeys" to { ControlsMenu(console, ::open, ::openMain, { capture = it }, ::readControls).show() })
        if (show(QuickMenuItem.WINDOW)) add("Window and full screen" to { openWindow() })
        if (show(QuickMenuItem.CUSTOMIZE)) add("Choose what this menu shows" to { quickMenuPage(console, ::open, ::openMain) })
        if (show(QuickMenuItem.RESTART)) add("Restart game" to { emulator.restart(); close() })
        add("Exit game" to { onQuit() })
    }, back = ::close))

    private val transfer = TransferPages(game, emulator, { menu }, ::open, ::openMain, ::picture) { note -> startAgain = note; onQuit() }
    /** Set when the game's saves were replaced: it is to start again, and says this. */
    var startAgain: String? = null
        private set

    private fun openCheats(back: () -> Unit) = CheatsMenu(game, emulator.cheatStore, emulator.cheats, ::open, ::say, back).show()

    private fun askExit(): Unit = open(MenuPage("Quit the game?", listOf("Quit" to { onQuit() }, "Keep playing" to ::close), 1, ::close,
        "Progress since your last in-game save is lost unless you have a save state."))

    private fun openWindow(): Unit = open(MenuPage("Window and full screen", listOf(
        (if (fullscreen) "Leave full screen" else "Full screen") to { fullscreen = !fullscreen; close() },
        "Fill the screen, with a title bar" to { window.maximize(); close() },
        "Large window" to { window.resize(0.85f, 0.85f); close() },
        "Medium window" to { window.resize(0.6f, 0.6f); close() },
        "Small window" to { window.resize(0.4f, 0.4f); close() },
        "Left edge to right edge, half as high" to { window.resize(1f, 0.5f); close() },
        "Top to bottom, half as wide" to { window.resize(0.5f, 1f); close() },
        "Start games in full screen: ${if (KeptWindow.gamesFullscreen) "on" else "off"}" to { KeptWindow.gamesFullscreen = !KeptWindow.gamesFullscreen; openWindow() },
        "Back" to ::openMain), 0, ::openMain, "Drag the window's edges for any other size: it is kept. F11 or Alt+Enter goes in and out of full screen."))

    private fun openPicture(row: Int = 0) {
        fun show(item: QuickMenuItem) = QuickMenuItems.shown(context, console, item)
        var at = row
        val settings = Settings(::open, { readPicture(); emulator.skipRepeats = RepeatSettings.skip(context); openPicture(at) }, ::say)
        val hidden = listOfNotNull("Tilt-shift blur".takeIf { !show(QuickMenuItem.TILT) }, "Integer scaling".takeIf { !show(QuickMenuItem.SCALING) })
        val shaders = if (!show(QuickMenuItem.SHADER)) emptyList() else
            listOf("Shader: ${Shaders.of(console).displayName}" to { ShaderMenu(console, ::open, { openPicture() }, ::say, ::chooseShader).show() })
        val rows = shaders + settings.pictureRows().filter { it.title !in hidden }.mapIndexed { i, it -> "${it.title}: ${it.value}" to { at = shaders.size + i; it.pick() } }
        open(MenuPage("Picture", rows + ("Back" to ::openMain), row, ::openMain, "For every game."))
    }

    // ---- rewinding by picture

    private fun openRewind() {
        if (rewinding != null) return
        emulator.paused = true
        emulator.rewindShots { shots, rate -> SwingUtilities.invokeLater {
            if (shots == null) { say("Nothing to rewind to yet."); if (menu == null) emulator.paused = false }
            else { held.clear(); presses.forget(); padSpent = pad.pressed; publish(); repeat.stop(); repeat.more = Pad.LEFT_BUTTON or Pad.RIGHT_BUTTON; rewinding = RewindChoice(shots, rate) }
        } }
    }

    /** Back to the game as it was. */
    fun cancelRewind() { if (rewinding?.leaving == false) closeRewind() }

    private fun closeRewind() {
        rewinding = null
        repeat.stop()
        repeat.more = 0
        padSpent = padSpent or pad.pressed
        if (menu == null) emulator.paused = false
        publish()
    }

    fun playFromRewind() {
        val choice = rewinding ?: return
        if (choice.leaving) return
        val shot = choice.shots[choice.at]
        if (shot.point == RewindShot.NOW) return closeRewind()
        choice.leaving = true
        emulator.rewindTo(shot) { ok -> SwingUtilities.invokeLater {
            if (!ok) { say("Couldn't go back to that moment."); return@invokeLater closeRewind() }
            // The game runs under the picked picture for a moment, so the one it left doesn't flash up.
            if (menu == null) emulator.paused = false
            Timer(REWIND_SETTLE_MS) { closeRewind() }.apply { isRepeats = false }.start()
        } }
    }

    private fun openSave() {
        val used = emulator.usedSlots()
        open(SavesPage("Save state", (1..SLOTS).map { slotLabel("Slot $it", used[it]) to { save(it) } }, slot - 1, ::openMain,
            (1..SLOTS).map { slotPicture("$it", it in used) }))
    }

    /** Only what there is to load. */
    private fun openLoad() {
        val special = listOf(Emulator.AUTO to "Where you last left it", Emulator.TOUCH to "Phone's quick save", Emulator.BEFORE_PACK to "Before pack changes").filter { emulator.stateTime(it.first) > 0 }
        val used = emulator.usedSlots().filterKeys { it in 1..SLOTS }.toSortedMap()
        val slots = special.map { (id, label) -> Triple(id, slotLabel(label, emulator.stateTime(id)), label.lowercase()) } +
            used.map { (slot, time) -> Triple("$slot", slotLabel("Slot $slot", time), "slot $slot") }
        if (slots.isEmpty()) return open(MenuPage("Load state", listOf("Back" to ::openMain), back = ::openMain, text = "There are no save states yet."))
        open(SavesPage("Load state", slots.map { (id, label, name) -> label to { load(id, name) } }, slots.indexOfFirst { it.first == "$slot" }.coerceAtLeast(0), ::openMain,
            slots.map { slotPicture(it.first, true) }))
    }

    private fun slotPicture(slot: String, used: Boolean) =
        SlotPicture(if (used) emulator.statePicture(slot) else null, if (used) "No picture: saved before pictures were kept" else "Empty")

    private fun undoSave() {
        emulator.undoSave { slot -> SwingUtilities.invokeLater { say(if (slot != null) "Slot $slot is as it was before the last save" else "Couldn't undo the save") } }
        close()
    }

    private fun undoLoad() {
        emulator.loadState(Emulator.UNDO_LOAD) { ok -> SwingUtilities.invokeLater { say(if (ok) "Back to before the last load" else "Couldn't undo the load") } }
        close()
    }

    private fun openScreens(): Unit = open(MenuPage("DS screens", DsLayout.entries.map { it.label to {
        dsLayout = it
        prefs.edit().putString("ds_layout", it.name).apply()
        close()
    } }, dsLayout.ordinal, ::openMain))

    private fun openPlace(): Unit = open(MenuPage("Companion", CompanionPlace.entries.map { it.label to { choose(it) } }, (placedByHand ?: place).ordinal, ::openMain))

    private fun openGuide(guide: Guide, row: Int = 0) {
        fun percents(title: String, choices: List<Int>, now: Int, at: Int, pick: (Int) -> Unit) = open(MenuPage(title,
            choices.map { "$it%" to { pick(it); openGuide(guide, at) } }, choices.indexOf(now).coerceAtLeast(0), { openGuide(guide, at) }))
        fun on(it: Boolean) = if (it) "on" else "off"
        open(MenuPage("Guide", listOf(
            "Show the guide: ${on(guide.shown)}" to { guide.show(!guide.shown); openGuide(guide) },
            "Warnings about what can be missed: ${on(guide.warns)}" to { guide.warn(!guide.warns); openGuide(guide, 1) },
            "Place: ${guide.place.label.lowercase()}" to {
                open(MenuPage("Place", GuidePlace.entries.map { it.label to { guide.put(it); openGuide(guide, 2) } }, guide.place.ordinal, { openGuide(guide, 2) }))
            },
            "Size: ${guide.size}%" to { percents("Size", listOf(70, 85, 100, 115, 130, 150, 175, 200), guide.size, 3, guide::resize) },
            "Opacity: ${guide.opacity}%" to { percents("Opacity", listOf(40, 55, 70, 85, 100), guide.opacity, 4, guide::fade) },
            "Second display: ${secondState()}" to { openSecondDisplay { openGuide(guide, 5) } },
            "Back" to ::openMain), row, ::openMain, (keysOf(Input.COMPANION, "shows and hides it") + keysOf(Input.COMPANION_BELOW, "turns the page") + keysOf(Input.COMPANION_BESIDE, "goes to the next marker, or further down")).trim()))
    }

    private fun secondState() = if (!second.on) "off" else if (second.display != null) "on" else "on, when there is one"

    private fun openSecondDisplay(back: () -> Unit) {
        val free = SecondDisplay.others(display())
        val name = if (guide != null) "guide" else "companion"
        fun use(on: Boolean, id: String? = null) { useDisplay(on, id); back() }
        val rows = listOf("Off" to { use(false) }, "Any display the game isn't on" to { use(true) }) + free.map { it.name to { use(true, it.id) } }
        open(MenuPage("Second display", rows + ("Back" to back), if (!second.on) 0 else free.indexOfFirst { it.id == second.wanted } + 2, back,
            "The $name fills it whenever it is there, and comes back when it is gone. " + if (free.isEmpty()) "There is only the game's display now: in Windows, press Win+P and pick Extend."
            else "A tablet that streams this PC counts once Windows extends the desktop to it."))
    }

    /** The game's companion packs and guides to pick from. */
    private fun openPacks(choices: List<PackManifest>): Unit = open(MenuPage("Companion or guide", choices.map { it.name + (if (GuideSpec.of(it.id) == null) " (companion)" else "") to { usePack(it); close() } } +
        ("Back" to ::openMain), choices.indexOfFirst { it.id == pack?.id }.coerceAtLeast(0), ::openMain))

    /** "F10 shows and hides it. ", for the first key and button [input] is on. */
    private fun keysOf(input: Input, does: String): String =
        listOfNotNull(controls.onKeyboard(input), controls.onPad(input)?.takeIf { device != null }).takeIf { it.isNotEmpty() }?.let { "${it.joinToString(" or ")} $does. " }.orEmpty()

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
            "Rewind style: ${if (rewind.screen) "pick a picture" else "hold the button"}" to { rewind(rewind.copy(screen = !rewind.screen), 4) },
        ), row, ::openMain))
    }

    private fun <T> pickOne(title: String, choices: List<T>, now: T, label: (T) -> String, picked: (T) -> Unit) =
        open(MenuPage(title, choices.map { label(it) to { picked(it) } }, choices.indexOf(now), { openSpeed() }))

    private fun openSixty() {
        val cheat = emulator.cheatStore.load().cheats.firstOrNull(SixtyFps::isCheat)
        when {
            emulator.isOcarina -> {
                val now = SixtyFps.ocarina(context)
                open(MenuPage("60 fps", OCARINA.map { (fps, label) -> label to { setOcarina(fps); close() } }, OCARINA.keys.indexOf(now), ::openMain))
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

    private fun setOcarina(fps: Int) {
        SixtyFps.saveOcarina(context, game.crc32, fps)
        emulator.setOcarina(fps)
        say(if (fps == 60 && !emulator.fastProcessor) "60 fps starts when the game starts again; 30 until then." else OCARINA.getValue(fps))
    }

    /** The hotkey: no questions, Ocarina of Time goes to the last one chosen. */
    private fun toggleSixty() {
        if (emulator.isOcarina) setOcarina(if (SixtyFps.ocarina(context) != 0) 0 else SixtyFps.ocarinaChoice(context)) else openSixty()
    }

    /** From the quick menu, or from the game with the hotkey: [back] goes to where it was opened. */
    private fun openAchievements(back: () -> Unit) {
        if (!RetroAchievements.isLoggedIn) return open(signInPage(::open, back) { back() })
        val from = menu
        RetroAchievements.achievements { sets, summary ->
            // Something else was opened or closed in the meantime.
            if (menu !== from) return@achievements
            open(AchievementPage.of(sets, summary, ::open, back))
        }
    }

    /** Saves what the game's achievements check as a file, and says where it is. */
    private fun exportRules() {
        fun page(text: String, vararg rows: Pair<String, () -> Unit>) = open(MenuPage("Export achievement rules", rows.toList() + ("Back" to ::openMain), 0, ::openMain, text))
        runCatching {
            val rules = RetroAchievements.achievementRules()
                ?: return page("There are no achievement rules for this game yet. They come from RetroAchievements a moment after the game starts, if it has achievements.")
            val folder = AppFiles.achievementRules.apply { mkdirs() }
            // Without what Windows doesn't take in a file's name.
            val file = java.io.File(folder, game.title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "").trim(' ', '.').ifEmpty { "game" } + ".json")
            file.writeText(rules)
            page("Saved to ${file.path}", "Open the folder" to { runCatching { java.awt.Desktop.getDesktop().open(folder) }.onFailure { say("The folder couldn't be opened.") } })
        }.onFailure { page("It couldn't be saved. ${it.message.orEmpty()}") }
    }

    fun choose(next: CompanionPlace) {
        place = next
        placedByHand = null
        shownByHand = null
        prefs.edit().putString("companion_place", next.name).apply()
        close()
    }

    /** What the game looks like now, for a save state. */
    private fun picture(): ByteArray? = frame?.let { StatePictures.of(it, shownAspect(this)) }

    private fun save(slot: Int) {
        emulator.saveState("$slot", picture()) { ok -> SwingUtilities.invokeLater { if (ok) say("Saved to slot $slot", slotPicture("$slot", true)) else say("Couldn't save") } }
        close()
    }

    private fun load(slot: String, name: String) {
        emulator.loadState(slot) { ok -> SwingUtilities.invokeLater { say(if (ok) "Loaded $name" else "There is nothing in $name") } }
        close()
    }

    /** The one quick save and quick load use, kept for each game. */
    private var slot: Int
        get() = emulator.settings.getInt("slot")?.takeIf { it in 1..SLOTS } ?: 1
        set(value) = emulator.settings.put("slot", value)

    private fun moveSlot(by: Int) {
        if (emulator.hardcore) return say("No save states in hardcore mode.")
        slot = (slot - 1 + by).mod(SLOTS) + 1
        val time = emulator.stateTime("$slot")
        say(slotLabel("Slot $slot", time), slotPicture("$slot", time > 0))
    }

    private fun slotLabel(name: String, time: Long?): String = time?.takeIf { it > 0 }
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
        if (first && popups.close()) return true
        if (code == KeyEvent.VK_ENTER && event.isAltDown) { if (first) fullscreen = !fullscreen; return true }
        val page = menu
        if (page != null) {
            val waiting = capture
            if (waiting != null && first && code != KeyEvent.VK_ESCAPE) { waiting(code, null); return true }
            when (code) {
                KeyEvent.VK_UP -> if (down) page.move(-1)
                KeyEvent.VK_DOWN -> if (down) page.move(1)
                KeyEvent.VK_LEFT -> if (page.fields.isNotEmpty()) return false else if (first) page.side(-1)
                KeyEvent.VK_RIGHT -> if (page.fields.isNotEmpty()) return false else if (first) page.side(1)
                KeyEvent.VK_DELETE -> if (page.fields.isNotEmpty()) return false else if (first) page.clearOrMore()
                KeyEvent.VK_INSERT -> if (page.fields.isNotEmpty()) return false else if (first) page.add?.invoke(page.row)
                KeyEvent.VK_PAGE_UP -> if (down) page.page(-1)
                KeyEvent.VK_PAGE_DOWN -> if (down) page.page(1)
                KeyEvent.VK_ENTER -> if (first) page.pick()
                KeyEvent.VK_ESCAPE -> if (first) { if (page.typing != null) page.typing = null else page.back() }
                else -> return page.fields.isEmpty()
            }
            return true
        }
        val choice = rewinding
        if (choice != null) {
            when {
                !down -> Unit
                code == KeyEvent.VK_LEFT -> choice.move(-1)
                code == KeyEvent.VK_RIGHT -> choice.move(1)
                code == KeyEvent.VK_PAGE_UP || controls.forKey(code)?.id == "l" -> choice.jump(-1)
                code == KeyEvent.VK_PAGE_DOWN || controls.forKey(code)?.id == "r" -> choice.jump(1)
                code == KeyEvent.VK_ENTER || controls.forKey(code)?.id == "a" -> if (first) playFromRewind()
                code == KeyEvent.VK_ESCAPE || controls.forKey(code)?.id in listOf("b", "rewind") -> if (first) cancelRewind()
            }
            return true
        }
        if (code == KeyEvent.VK_F11) { if (first) fullscreen = !fullscreen; return true }
        val input = controls.forKey(code) ?: return false
        if (first) { if (!act(input)) held += input } 
        // Another key for the same may still be down.
        else if (!down && heldKeys.none { controls.forKey(it) == input }) held -= input
        publish()
        return true
    }

    /** What an input does once when pressed; false for the ones that count while held. */
    private fun act(input: Input): Boolean {
        when (input) {
            Input.MENU -> openMain()
            Input.COMPANION -> toggleCompanion()
            Input.COMPANION_BESIDE -> toggleCompanion(CompanionPlace.BESIDE)
            Input.COMPANION_BELOW -> toggleCompanion(CompanionPlace.BELOW)
            Input.REWIND -> if (!rewindSettings.enabled) say("Rewind is off: turn it on in Settings.") else if (rewindSettings.screen) openRewind() else return false
            Input.FAST_FORWARD -> if (controls.fastForwardToggles) fastForwarding = !fastForwarding else return false
            Input.CHEATS -> if (emulator.hardcore) say("No cheats in hardcore mode.") else openCheats(::close)
            Input.ACHIEVEMENTS -> openAchievements(::close)
            Input.SAVE -> if (emulator.hardcore) say("No save states in hardcore mode.") else save(slot)
            Input.LOAD -> if (emulator.hardcore) say("No save states in hardcore mode.") else load("$slot", "slot $slot")
            Input.NEXT_SLOT -> moveSlot(1)
            Input.PREVIOUS_SLOT -> moveSlot(-1)
            Input.SIXTY_FPS -> if (emulator.hardcore) say("No cheats in hardcore mode.") else toggleSixty()
            Input.EXIT -> askExit()
            else -> return false
        }
        return true
    }

    /** With a stick of its own the console gets the left stick as one; the others get it as the D-pad. */
    private fun pressed(state: Pad.State) = if (console.hasStick && menu == null && rewinding == null) state.pressed else state.pressed or state.leftAsPad

    private fun readControls() { controls = Controls(console, device?.id, device?.kind ?: Pad.Kind.XBOX) }

    /** Another controller is played with, or none: each may have its own buttons. */
    private fun onDevice(next: Pad.Device?) {
        val before = device
        device = next
        readControls()
        presses.forget()
        pointer = null
        if (next != null) say("${Pads.name(next.id)} connected" + if (ControlSetups.hasPad(next.id)) ", with its own buttons" else "")
        else if (before != null) say("${Pads.name(before.id)} disconnected")
        publish()
    }

    private fun point() {
        close()
        pointer = runCatching { Pointer() }.getOrNull() ?: return say("The mouse can't be moved here.")
        say("The left stick points, ${Pad.short(Pad.A)} taps, the right stick scrolls. ${Pad.short(Pad.B)} ends it.")
    }

    /** What a press does where one button after another is what counts. */
    private fun onPress(new: Int) {
        val page = menu
        val choice = rewinding
        if (choice != null) when {
            new and Pad.LEFT != 0 -> choice.move(-1)
            new and Pad.RIGHT != 0 -> choice.move(1)
            new and Pad.LEFT_BUTTON != 0 -> choice.jump(-1)
            new and Pad.RIGHT_BUTTON != 0 -> choice.jump(1)
            new and Pad.A != 0 -> playFromRewind()
            new and Pad.B != 0 || controls.forPad(new).any { it == Input.REWIND } -> cancelRewind()
        } else if (page != null) {
            val closes = page.typing == null && (new and Pad.START != 0 || controls.forPad(new).any { it == Input.MENU })
            if (closes) close() else page.onPad(new)
        }
    }

    private fun onPad(state: Pad.State) {
        val before = pressed(pad)
        pad = state
        val now = pressed(state)
        val new = now and before.inv()
        padSpent = padSpent and now
        if (!away && (menu != null || rewinding != null)) repeat.follow(new, now) else repeat.stop()
        if (!playing || pointer != null) presses.forget()
        pointer?.let { if (menu == null && rewinding == null && !away) { if (!it.onPad(state, new) || controls.forPad(new).any { input -> input == Input.MENU }) { pointer = null; padSpent = padSpent or now }; publish(); return } }
        // What is let go of counts too, for the hotkey button.
        if (playing && (new == 0 || popups.complete == null)) presses.follow(controls, now and padSpent.inv()).forEach { if (playing) act(it) }
        else if (!away && new != 0) {
            val waiting = capture
            if (popups.close()) padSpent = padSpent or now
            else if (waiting != null) {
                padSpent = padSpent or now
                waiting(null, Integer.lowestOneBit(new))
            } else if (rewinding != null || menu != null) {
                padSpent = padSpent or now
                onPress(new)
            }
        }
        publish()
    }

    private val playing get() = !away && menu == null && rewinding == null

    private fun tap(button: Int) {
        tapped = button
        untap.restart()
    }

    /** Hands the emulator everything held now. */
    private fun publish() {
        val sticks = if (playing && pointer == null) pad.sticks else Pad.NOTHING.sticks
        val inputs = if (!playing) emptySet() else if (pointer != null) held else held + presses.held(controls) + controls.forPad(tapped).filter { it.bit != 0 }
        if (!playing) { fastForwarding = false; tapped = 0 }
        emulator.keys = inputs.fold(0) { bits, input -> bits or input.bit }
        emulator.fastForward = fastForwarding || Input.FAST_FORWARD in inputs && !controls.fastForwardToggles
        emulator.rewind = Input.REWIND in inputs
        if (!console.hasStick || NativeLibs.loaded == null) return
        var x = inputs.filter { it.stick == 0 }.sumOf { it.x.toDouble() }.toFloat()
        var y = inputs.filter { it.stick == 0 }.sumOf { it.y.toDouble() }.toFloat()
        if (x != 0f && y != 0f) { x *= 0.7071f; y *= 0.7071f }
        if (playing && x == 0f && y == 0f) { x = sticks[0]; y = sticks[1] }
        NativeCore.setAnalog(0, x, y)
        // The C buttons.
        if (console == Console.N64) NativeCore.setAnalog(1, sticks[2], sticks[3])
    }

    /** The stylus on the DS's bottom screen, in its own pixels. */
    fun touch(x: Int, y: Int, down: Boolean) { if (NativeLibs.loaded == Console.NDS) NativeCore.setTouch(x.coerceIn(0, 255), y.coerceIn(0, 191), down) }

    companion object {
        private const val SLOTS = 999
        private const val REWIND_SETTLE_MS = 100
        /** Ocarina of Time's frame rates. */
        private val OCARINA = linkedMapOf(0 to "Off (20, as on the N64)", 30 to "30 fps", 60 to "60 fps")

        fun savedPlace(): CompanionPlace {
            val saved = AppFiles.context.getSharedPreferences("player", Context.MODE_PRIVATE).getString("companion_place", null)
            return CompanionPlace.entries.firstOrNull { it.name == saved } ?: CompanionPlace.AUTO
        }
    }
}
