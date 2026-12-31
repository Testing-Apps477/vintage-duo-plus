package desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.khumam.gbaduo.achievements.HardcoreMode
import com.khumam.gbaduo.achievements.RetroAchievements
import com.khumam.gbaduo.cheats.CheatSession
import com.khumam.gbaduo.cheats.CheatStore
import com.khumam.gbaduo.companion.CompanionSnapshot
import com.khumam.gbaduo.companion.LuaScript
import com.khumam.gbaduo.companion.NativeCoreMemoryReader
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.companion.RetainedScriptSnapshot
import com.khumam.gbaduo.companion.RomVersion
import com.khumam.gbaduo.companion.WideMode
import com.khumam.gbaduo.companion.WideState
import com.khumam.gbaduo.companion.WritePermission
import com.khumam.gbaduo.disc.Bios
import com.khumam.gbaduo.disc.DiscFiles
import com.khumam.gbaduo.disc.PsxEmulator
import com.khumam.gbaduo.disc.PsxSettings
import com.khumam.gbaduo.disc.PsxTextures
import com.khumam.gbaduo.ds.DsBios
import com.khumam.gbaduo.ds.DsSettings
import com.khumam.gbaduo.emu.CompanionButtonInput
import com.khumam.gbaduo.emu.CompanionCursorProfile
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.EmuThread.WriteAccess
import com.khumam.gbaduo.emu.FeMapCursorNavigator
import com.khumam.gbaduo.emu.GameScriptAccess
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.emu.RewindPicture
import com.khumam.gbaduo.emu.RewindSettings
import com.khumam.gbaduo.emu.RewindShot
import com.khumam.gbaduo.emu.RewindTimeline
import com.khumam.gbaduo.emu.Rewinder
import com.khumam.gbaduo.emu.WideFallback
import com.khumam.gbaduo.emu.WideSize
import com.khumam.gbaduo.emu.WideView
import com.khumam.gbaduo.library.RomArchive
import com.khumam.gbaduo.n64.N64Settings
import com.khumam.gbaduo.n64.N64Textures
import com.khumam.gbaduo.n64.SixtyFps
import com.khumam.gbaduo.n64.SixtyFpsSession
import com.khumam.gbaduo.n64.Widescreen
import com.khumam.gbaduo.n64.WidescreenNative
import com.khumam.gbaduo.player.AutoState
import com.khumam.gbaduo.player.FastForwardSpeed
import com.khumam.gbaduo.player.GameSpeed
import com.khumam.gbaduo.psp.PspSaves
import com.khumam.gbaduo.psp.PspSettings
import com.khumam.gbaduo.psp.PspSystem
import com.khumam.gbaduo.storage.GameSettings
import com.khumam.gbaduo.transfer.DesktopLayout
import com.khumam.gbaduo.transfer.SaveFiles
import com.khumam.gbaduo.transfer.TransferNames
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

/**
 * Runs the game and its pack's scripts on a thread of its own: every NativeCore call that touches the core happens there,
 * between frames. The desktop counterpart of the phone app's EmuThread.
 */
class Emulator(
    private val game: Game,
    /** [usePack] changes it. */
    @Volatile private var pack: PackManifest?,
    private val onFrame: (Frame) -> Unit,
    private val onSnapshot: (Map<String, Any?>) -> Unit,
    private val onActionResult: (Any) -> Unit,
    /** The pack is about to change the game and the player hasn't said yes or no yet. */
    private val onConsentNeeded: () -> Unit,
    private val onFailed: (String) -> Unit,
) : Thread(null, null, "emulator", STACK_BYTES) {

    private val console = game.platform.console
    private val context = AppFiles.context

    @Volatile var keys = 0
    @Volatile var paused = false
    /** Show a picture only when it differs from the last. */
    @Volatile var skipRepeats = RepeatSettings.skip(AppFiles.context)
    /** A shader draws the pictures. It may change from frame to frame by itself, so it gets the repeats of a 2D console too. */
    @Volatile var shaded = false
    @Volatile var fastForward = false
    @Volatile var rewind = false
    @Volatile var ending = false

    @Volatile var fastForwardSpeed = FastForwardSpeed.get(context)
    @Volatile var speed = GameSpeed.get(context) / 100.0

    /** Read once: switching it never changes a game in progress. */
    val hardcore = HardcoreMode.enabled(context)

    val folder: File = AppFiles.saveFolder(game.crc32)
    val settings = GameSettings(File(folder, "settings.json"))
    val cheats = CheatSession(undone = { console == Console.N64 && SixtyFps.isCheat(it) })
    val cheatStore = CheatStore.forGameDir(folder)
    private var sixtyFps: SixtyFpsSession? = null
    /** This N64 game has a widescreen code and cheats are allowed, or this PS1 game is on SwanStation with a graphics card. Known once the game has started. */
    var hasWidescreen by mutableStateOf(false)
        private set
    /** Whether that code is in the game; on the PS1, whether 3D scenes are drawn for 16:9. */
    @Volatile var widescreen = false
    /** Whether what the game draws flat comes out in shape for 16:9. */
    @Volatile var wideFlat = false

    // The pack
    @Volatile var writeAccess = WriteAccess.NONE
    @Volatile var writePermission = WritePermission.NONE
    @Volatile var wideMode = WideMode.OFF
    /** The companion leaves the game's window to the game. */
    @Volatile var wideFits = false
    /** Wide view can show this game: a GBA pack that knows its world, or a SNES or NES game that the core knows. */
    var canWiden by mutableStateOf(false)
        private set
    /** The room the game's picture has on screen, in pixels, for Wide view. */
    @Volatile var room = WideSize(0, 0)

    private val requests = ConcurrentLinkedQueue<() -> Unit>()
    private val calls = ConcurrentLinkedQueue<Pair<String, List<Any?>>>()
    @Volatile private var ui: Map<String, Any?> = emptyMap()
    @Volatile private var uiChanged = false
    @Volatile private var snapshotWanted = true
    private val retained = RetainedScriptSnapshot()
    private var scriptActive = false
    private var unsupported: String? = null
    private var framesSinceSnapshot = 0
    /** Waiting for the next picture. */
    private var snapshot: Map<String, Any?>? = null
    private var consentAsked = false
    private var safetyState = false

    private var frameHook = false
    private var wideHook = false
    private var ownWide: String? = null
    private val wideFallback = WideFallback()
    private var wideShown = WideView.OFF
    private var wideProbed = WideView.OFF

    private var rewinder: Rewinder? = null
    private var timeline: RewindTimeline<RewindPicture>? = null
    @Volatile var framesRun = 0L
        private set
    @Volatile private var showNext = false
    /** The frame to go on from where the game was left; -1 for not. */
    private var autoLoadAt = -1L
    private var pspSaves: PspSaves? = null
    private val border = BorderTrim()
    private val pacer = FramePacer()
    private val step = ScreenStep()
    private val pictures = PictureQueue(Frame::close)

    init { isDaemon = true; priority = MAX_PRIORITY }

    fun setUi(state: Map<String, Any?>) { ui = state; uiChanged = true; snapshotWanted = true }
    fun call(name: String, args: List<Any?>) { calls += name to args; snapshotWanted = true }
    /** The window starts to draw [frame]. */
    fun drawn(frame: Frame) {
        if (frame.shownAt != 0L) step.drawn(System.nanoTime() - frame.shownAt)
        frame.shownAt = 0
    }
    fun requestSnapshot() { snapshotWanted = true }

    /** The player's answer to [onConsentNeeded]. The first yes saves a state to go back to before the pack's first change. */
    fun answerConsent(allowed: Boolean) {
        safetyState = allowed && !File(statePath(BEFORE_PACK)).exists()
        writeAccess = if (allowed) WriteAccess.ALLOWED else WriteAccess.NONE
        writePermission = if (allowed) WritePermission.ALLOWED else WritePermission.DENIED
        consentAsked = false
        snapshotWanted = true
    }

    /** The slot the last save went to, while that can be undone. */
    @Volatile private var undoSaveSlot: String? = null
    val canUndoSave get() = undoSaveSlot != null
    val canUndoLoad get() = File(statePath(UNDO_LOAD)).isFile

    /** [picture]: what the game looks like, as a .png file. */
    fun saveState(slot: String, picture: ByteArray?, done: (Boolean) -> Unit) = request {
        val path = statePath(slot)
        undoSaveSlot = null
        if (File(path).exists()) copyState(path, statePath(UNDO_SAVE)) else deleteState(statePath(UNDO_SAVE))
        val ok = writeState(path)
        if (ok) { undoSaveSlot = slot; writePicture(path, picture) }
        done(ok)
    }

    fun loadState(slot: String, done: (Boolean) -> Unit) = request {
        val path = statePath(slot)
        if (!File(path).isFile) return@request done(false)
        if (slot != UNDO_LOAD) writeState(statePath(UNDO_LOAD))
        val ok = readState(path)
        if (ok && slot == UNDO_LOAD) deleteState(path)
        done(ok)
    }

    /** The moments that can be gone back to, null when there are none yet, and how many frames a second the game has. */
    fun rewindShots(done: (List<RewindShot<RewindPicture>>?, rate: Double) -> Unit) = request {
        done(timeline?.shots(), NativeCore.frameRate().takeIf { it in 30.0..120.0 } ?: 60.0)
    }
    fun rewindTo(shot: RewindShot<RewindPicture>, done: (Boolean) -> Unit) = request {
        val ok = timeline?.goTo(shot) == true
        if (ok) { retained.clear(); snapshotWanted = true }
        done(ok)
    }

    /** Puts back the state the last save replaced, or empties the slot when there was none. Tells which slot that was. */
    fun undoSave(done: (slot: String?) -> Unit) = request {
        val slot = undoSaveSlot ?: return@request done(null)
        val before = statePath(UNDO_SAVE)
        if (!File(before).exists()) deleteState(statePath(slot))
        else if (copyState(before, statePath(slot)).isFailure) return@request done(null)
        undoSaveSlot = null
        deleteState(before)
        done(slot)
    }

    /** The game's save and save states, for a transfer to another device. */
    val saveFiles = SaveFiles(folder, DesktopLayout(console == Console.PSX))
    /** On the PS1, the emulator whose save states this game loads now. */
    val stateEmulator: String? get() = if (console != Console.PSX) null else if (PsxEmulator.of(settings) == PsxEmulator.PCSX) TransferNames.PCSX else TransferNames.SWAN

    /** Brings [saveFiles] up to date with the game, also while it is paused: its save and, with Auto save, the state it can go on from. */
    fun writeSaves(picture: ByteArray?, done: () -> Unit) = request {
        NativeCore.flushSave()
        if (AutoState.save(context) && !hardcore && writeState(statePath(AUTO))) writePicture(statePath(AUTO), picture)
        pspSaves?.let { runCatching { it.pack() } }
        done()
    }

    /** Ends the game without Auto save's state, as its files are about to be replaced. Blocking; false when it doesn't end. */
    fun endUnsaved(): Boolean {
        unsaved = true
        ending = true
        join(20_000)
        return !isAlive
    }
    @Volatile private var unsaved = false

    fun restart() = request { NativeCore.reset(); RetroAchievements.gameReset(); retained.clear() }
    fun setDisc(index: Int, done: (Boolean) -> Unit) = request { done(NativeCore.setDisc(index)) }
    fun toggleSixtyFps(done: (Int) -> Unit) { sixtyFps?.toggle(done) }
    fun setOcarina(fps: Int) { sixtyFps?.ocarina = fps }
    val isOcarina get() = sixtyFps?.isOcarina == true
    val fastProcessor get() = sixtyFps?.fastProcessor == true

    fun stateTime(slot: String): Long = File(statePath(slot)).lastModified()
    /** Every numbered slot with a state in it, and when it was saved: one look at the folder, not one for each slot. */
    fun usedSlots(): Map<Int, Long> {
        val (before, after) = File(statePath("*")).name.split('*')
        return folder.listFiles().orEmpty().filter { it.name.startsWith(before) && it.name.endsWith(after) }
            .mapNotNull { file -> file.name.removePrefix(before).removeSuffix(after).toIntOrNull()?.let { it to file.lastModified() } }.toMap()
    }
    /** What the game looked like when [slot] was saved. Not there for one saved before pictures were kept. */
    fun statePicture(slot: String) = File(statePath(slot) + ".png")
    /** The picture for the state written as the game is left. */
    @Volatile var lastPicture: ByteArray? = null

    private fun request(action: () -> Unit) { requests += action }

    // The cores split paths at '/', which Windows takes as well.
    private fun path(name: String) = File(folder, name).absolutePath.replace('\\', '/')

    /** The two PS1 emulators can't load each other's states. */
    private fun statePath(slot: String) =
        path(if (console == Console.PSX && PsxEmulator.of(settings) == PsxEmulator.PCSX) "state-$slot-pcsx.state" else "state-$slot.state")

    private fun writeState(path: String): Boolean {
        val partial = File("$path.part")
        if (!NativeCore.saveState(partial.path.replace('\\', '/'))) { partial.delete(); return false }
        java.nio.file.Files.move(partial.toPath(), File(path).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        RetroAchievements.saveProgress(path)
        return true
    }

    private fun readState(path: String): Boolean {
        val ok = NativeCore.loadState(path)
        if (ok) { RetroAchievements.loadProgress(path); retained.clear(); snapshotWanted = true; showNext = true }
        return ok
    }

    private fun writePicture(path: String, picture: ByteArray?) {
        val file = File("$path.png")
        // Better none than the last state's.
        if (picture == null || runCatching { file.writeBytes(picture) }.isFailure) file.delete()
    }

    private fun deleteState(path: String) = STATE_FILES.forEach { File(path + it).delete() }

    private fun copyState(from: String, to: String) = runCatching {
        for (end in STATE_FILES) {
            val source = File(from + end)
            if (source.exists()) source.copyTo(File(to + end), overwrite = true) else File(to + end).delete()
        }
    }

    override fun run() {
        try {
            folder.mkdirs()
            saveFiles.recover()
            if (!load()) {
                onFailed("This game couldn't be started.")
                return
            }
        } catch (e: Throwable) {
            e.printStackTrace()
            onFailed("This game couldn't be started: ${e.message}")
            return
        }
        val speaker = Speaker()
        try {
            listOf(UNDO_SAVE, UNDO_LOAD).forEach { deleteState(statePath(it)) }
            RetroAchievements.gameStarted()
            // The N64's and PSP's emulators only take a state once the game is running.
            autoLoadAt = if (AutoState.load(context) && !hardcore && File(statePath(AUTO)).isFile) (if (console == Console.N64 || console == Console.PSP) 30 else 0) else -1
            startRewind()
            cheats.request(cheatStore.load().active())
            loadScripts()
            if (console == Console.SNES || console == Console.NES) canWiden = NativeCore.setWide(WideView.TV_MAX_WIDTH, console.frameHeight) > console.frameWidth
            if (console == Console.GBA && ownWide == null) thread(isDaemon = true) {
                runCatching { WideScripts.fetch(game) }.getOrNull()?.let { request { useWideScript(it) } }
            }
            play(speaker)
            if (!unsaved && AutoState.save(context) && !hardcore && writeState(statePath(AUTO))) writePicture(statePath(AUTO), lastPicture)
        } finally {
            speaker.close()
            LuaScript.unload()
            NativeCore.unloadGameScript()
            RetroAchievements.gameStopped()
            rewinder?.stop()
            timeline?.stop()
            sixtyFps?.stopped()
            if (console == Console.N64) N64Settings.started(context)
            NativeCore.unload() // writes the save
            pspSaves?.let { runCatching { it.pack() } }
        }
    }

    /** A game's file as the core reads it: itself, or unpacked from its zip or 7z. */
    private fun romFile(): File {
        if (!RomArchive.isArchiveName(game.file.name)) return game.file
        val rom = game.file.inputStream().buffered().use { RomArchive.readRom(game.file.name, it) } ?: return game.file
        AppFiles.unpacked.listFiles()?.forEach { it.delete() }
        AppFiles.unpacked.mkdirs()
        return File(AppFiles.unpacked, "%08x.".format(game.crc32) + rom.fileName.substringAfterLast('.')).apply { writeBytes(rom.bytes) }
    }

    private fun File.forCore() = absolutePath.replace('\\', '/')

    private fun load(): Boolean {
        NativeCore // the console's library
        val save = path("game.sav")
        return when (console) {
            Console.NDS -> {
                DsSettings.apply(context)
                NativeCore.loadFile(romFile().forCore(), save, freshSystem(DsBios::linkInto).forCore(), game.crc32)
            }
            Console.PSX -> {
                PsxTextures.setLastGame(context, game.gameCode)
                if (PsxTextures.packFor(context, game.gameCode) != null && PsxEmulator.chosen(settings) == null) {
                    PsxEmulator.choose(settings, PsxEmulator.SWANSTATION)
                }
                PsxSettings.start(context, settings, game.gameCode)
                val disc = if (game.discs.size < 2) game.file
                    else File(folder, "discs.m3u").apply { writeText(DiscFiles.playlist(game.discs.map { it.forCore() })) }
                NativeCore.loadDisc(disc.forCore(), save, freshSystem(Bios::linkInto).forCore(), game.gameCode, game.crc32)
                    .also { hasWidescreen = it && NativeCore.psxOnSwanStation() && NativeCore.psxOnGpu() }
            }
            Console.N64 -> {
                val rom = romFile()
                val active = cheatStore.load().active()
                val header = rom.inputStream().use { it.readNBytes(0x40) }
                N64Textures.setLastGame(context, N64Textures.internalName(header))
                N64Settings.sixtyFpsGame = SixtyFps.expected(context, game.crc32, active, !hardcore)
                val safe = N64Settings.beginStart(context)
                if (safe) android.widget.Toast.show("The last start didn't get going, so this one uses safe settings.")
                N64Settings.apply(context)
                val system = N64Textures.systemDir(context).apply { mkdirs() }
                fun start() = NativeCore.loadFile(rom.forCore(), save, system.forCore(), game.crc32)
                // A PC without Vulkan: the safe settings draw with OpenGL.
                val started = start() || !safe && N64Settings.beginStart(context) && run { N64Settings.apply(context); start() }
                started.also { ok ->
                    if (ok && !hardcore) hasWidescreen = Widescreen.codeFor(rom, header)?.let(WidescreenNative::set) == true
                    if (ok) sixtyFps = SixtyFpsSession(SixtyFps.saved(context, game.crc32), { SixtyFps.save(context, game.crc32, it) }).apply {
                        fastProcessor = N64Settings.fastProcessor(context)
                        ocarina = if (hardcore) 0 else SixtyFps.ocarina(context)
                    }
                }
            }
            Console.PSP -> {
                PspSettings.apply(context)
                val saves = PspSaves(folder).also { it.unpack(); pspSaves = it }
                NativeCore.loadFile(game.file.forCore(), saves.memoryStick.forCore(), PspSystem.dir(context).forCore(), game.crc32)
            }
            else -> {
                val rom = game.file.inputStream().buffered().use { RomArchive.readRom(game.file.name, it) }
                rom != null && NativeCore.load(rom.bytes, save)
            }
        }
    }

    /** The player's BIOS files in a folder of this session's own. */
    private fun freshSystem(link: (android.content.Context, File) -> File): File {
        val parent = File(AppFiles.home, "session").apply { deleteRecursively(); mkdirs() }
        return link(context, parent)
    }

    private fun startRewind() {
        val wanted = RewindSettings.load(context)
        if (wanted.screen) {
            timeline = RewindTimeline.start(wanted, hardcore, console, RewindPicture::take, { it.bytes })
            return
        }
        val least = when {
            console == Console.NDS -> 20
            console == Console.N64 || console == Console.PSP || (console == Console.PSX && NativeCore.psxOnSwanStation()) -> 4
            else -> 1
        }
        rewinder = Rewinder.start(wanted.copy(granularity = maxOf(wanted.granularity, least)), hardcore,
            pictures = console == Console.NDS, pictureStep = wanted.granularity)
    }

    private fun play(speaker: Speaker) {
        val frameNanos = NativeCore.frameRate().takeIf { it in 30.0..120.0 }?.let { (1e9 / it).toLong() } ?: 16_743_000L
        var next = System.nanoTime()
        var silent = false
        var rewinding = false
        var shownSerial = -1
        var age = 0
        var snapshotHeld = 0
        var lastLooks = 0L
        val navigator = CompanionCursorProfile.resolve(pack, game.gameCode, game.crc32)
            ?.let { FeMapCursorNavigator(NativeCore::rawRead8, NativeCore::rawRead16, NativeCore::rawRead32, it) }
        val buttons = CompanionButtonInput()
        while (!ending) {
            val passStart = System.nanoTime()
            RetroAchievements.serviceCommands()
            cheats.service(hardcore)
            sixtyFps?.service(framesRun)
            while (true) (requests.poll() ?: break)()
            if (autoLoadAt in 0..framesRun) {
                autoLoadAt = -1
                if (!readState(statePath(AUTO))) System.err.println("The auto state didn't load")
            }
            if (paused && !showNext) {
                if (!silent) { speaker.pause(); silent = true }
                if (snapshotWanted) { companion(); tellSnapshot() }
                NativeCore.takeScriptFocusUnit()
                NativeCore.takeScriptButtons()
                RetroAchievements.paused()
                sleep(12)
                next = System.nanoTime()
                continue
            }
            if (silent) { speaker.resume(); silent = false }
            val focus = NativeCore.takeScriptFocusUnit()
            val pressed = NativeCore.takeScriptButtons()
            if (focus != 0) { buttons.cancel(); navigator?.focus(focus, true) }
            if (pressed != 0) { navigator?.cancel(); buttons.request(pressed) }

            val back = rewind && rewinder != null
            if (back != rewinding) {
                rewinding = back
                if (back) { navigator?.cancel(); buttons.cancel(); retained.clear() } else rewinder?.resume()
            }
            val fast = fastForward && !hardcore && !back
            val frames = if (fast) fastForwardSpeed else 1
            val tempo = if (hardcore || back) 1.0 else speed
            val wanted = (frameNanos / tempo).toLong()
            val pass = step.pace(wanted)
            speaker.stretch = pass.toDouble() / wanted
            applyWide()
            if (back) stepBack(speaker) else repeat(frames) { i ->
                val held = keys
                val sent = if (buttons.active) buttons.keys(held) else navigator?.keys(held) ?: held
                if (i < frames - 1 && rewinder?.pictures != true && (console == Console.NDS || console.drawnByGpu)) NativeCore.skipNextReadback()
                serviceWide()
                NativeCore.runFrame(sent)
                framesRun++
                runGameScript()
                RetroAchievements.frame()
                speaker.pump(play = !fast || i == 0)
                rewinder?.afterFrame()
                timeline?.afterFrame()
                companion()
            }
            if (console == Console.N64 && framesRun == 300L) N64Settings.started(context)
            // A game at 20 or 30 fps has each picture up for several frames. The repeats aren't shown again (RepeatSettings):
            // the N64's and PSP's emulators often know one without looking, the rest are told by their pixels.
            val skip = skipRepeats && (console.drawnByGpu || !shaded)
            val serial = if (console.drawnByGpu) NativeCore.pictureSerial() else shownSerial + 1
            if (serial != shownSerial) age = if (console.drawnByGpu) NativeCore.pictureAge() else 0
            if (serial != shownSerial || showNext || !skip) {
                shownSerial = serial
                frame()?.let {
                    val looks = if (skip) it.fingerprint() else 0
                    if (skip && looks == lastLooks && !showNext) it.close() else pictures.add(it, framesRun, age)
                    lastLooks = looks
                }
            }
            val shown = pacer.showAt(next, System.nanoTime(), pass)
            Clock.sleepUntil(shown)
            val picture = pictures.next(framesRun, all = showNext || fast || back)
            // Together with a picture, so the window is drawn once for both: between two pictures of a 20 fps game it would be
            // a frame of its own to Lossless Scaling.
            if (snapshot != null && (picture != null || ++snapshotHeld > MOST_HELD)) { tellSnapshot(); snapshotHeld = 0 }
            picture?.let { it.shownAt = shown; onFrame(it) }
            showNext = false
            if (pspSaves != null && framesRun % 120 == 0L) runCatching { pspSaves?.packWhenSettled() }
            next += pass + step.correction(shown)
            // A frame that ran long is made up by the next ones, each of which still gets nearly all of its time: as
            // fast as they go, every hitch was followed by a burst that showed as the game speeding up. A long stall isn't made up.
            val now = System.nanoTime()
            if (now <= next) Clock.sleepUntil(next)
            else if (now - next > pass * CATCH_UP_FRAMES) next = now
            else Clock.sleepUntil(passStart + FramePacer.shortest(pass))
        }
    }

    private fun serviceWide() {
        if (!hasWidescreen) return
        if (console == Console.PSX) return NativeCore.setPsxWidescreen(widescreen)
        WidescreenNative.service(widescreen)
        WidescreenNative.flat(wideFlat)
    }

    private fun stepBack(speaker: Speaker) {
        val step = rewinder?.stepBack() ?: return
        if (rewinder?.pictures == true || step == Rewinder.EMPTY || step == Rewinder.HOLD) return
        // The loaded moment has no picture of its own: the frame after it does.
        serviceWide()
        NativeCore.runFrame(0)
        framesRun++
        if (console == Console.PSX || console == Console.N64) {
            var extra = 0
            while (!NativeCore.framePresented() && extra++ < 3) NativeCore.runFrame(0)
        }
        speaker.pump(play = true)
        companion()
    }

    private fun frame(): Frame? {
        val width = NativeCore.frameWidth()
        val height = NativeCore.frameHeight()
        if (console == Console.NDS) {
            val top = NativeCore.screenBuffer(0)?.let { Picture.of(it, width, height) } ?: return null
            return Frame(top, NativeCore.screenBuffer(1)?.let { Picture.of(it, width, height) })
        }
        val pixels = NativeCore.videoBuffer() ?: return null
        if (console == Console.PSX) return Picture.of(pixels, width, height)?.let { Frame(it, wide = NativeCore.psxPictureWide()) }
        if (console != Console.N64) return Picture.of(pixels, width, height)?.let { Frame(it, widened = if (canWiden) NativeCore.videoWidth().toFloat() / console.frameWidth else 1f) }
        var kept = BorderTrim.Part(0, 0, width, height)
        return Picture.of(pixels, width, height, border) { kept = it }?.let {
            Frame(it, keptWidth = it.width.toFloat() / width, keptHeight = it.height.toFloat() / height, keptLeft = kept.x.toFloat() / width, keptTop = kept.y.toFloat() / height)
        }
    }

    /** Another pack for the running game. */
    fun usePack(next: PackManifest) = request {
        LuaScript.unload()
        NativeCore.unloadGameScript()
        scriptActive = false
        unsupported = null
        frameHook = false
        wideHook = false
        consentAsked = false
        calls.clear()
        retained.clear()
        snapshot = null
        pack = next
        loadScripts()
        snapshotWanted = true
    }

    private fun loadScripts() {
        if (console == Console.GBA) ownWide = WideScripts.own(NativeCore.gameCode()) { NativeCore.rawRead8(0x08000000L + it) }
        val packDir = loadPackScripts()
        if (console != Console.GBA) return
        ownWide?.let { own ->
            // After the pack's own game script, if it has one: a function of its own, so that neither sees the other's locals.
            val dir = packDir?.second.orEmpty()
            val whole = "${packDir?.first.orEmpty()}\ndo\n$own\nend\n"
            if (NativeCore.loadGameScript(whole, dir)) wideHook = true
            else {
                System.err.println("wide view: ${NativeCore.lastGameError()}")
                if (packDir != null) NativeCore.loadGameScript(packDir.first, dir)
            }
        }
        canWiden = wideHook
        if (ownWide == null) WideScripts.find(game)?.let(::useWideScript)
        if (!canWiden && wideShown != WideView.OFF) {
            wideShown = WideView.OFF
            NativeCore.setWide(wideShown.width, wideShown.height)
        }
    }

    /** The wide view of another pack for this game, when the one that is used has no game script of its own. */
    private fun useWideScript(script: WideScripts.Script) {
        if (wideHook || frameHook || pack?.gameScriptFile != null) return
        if (!NativeCore.loadGameScript(script.source, script.dir.absolutePath.replace('\\', '/'))) return System.err.println("${script.dir.name}: ${NativeCore.lastGameError()}")
        wideHook = NativeCore.gameHas("wide")
        canWiden = wideHook
        snapshotWanted = true
    }

    /** The pack's page and game script; the game script that runs now, if it has one, with the pack's folder. */
    private fun loadPackScripts(): Pair<String, String>? {
        val pack = pack ?: return null
        val packDir = File(AppFiles.packsDir, pack.id)
        val code = NativeCore.gameCode()
        val variant = if (pack.variants.isEmpty()) null
        else pack.variantFor(code, RomVersion.of(code, NativeCore::rawRead8), NativeCore.crc32())
        NativeCore.setGameVariant(variant?.id)
        NativeCore.setWriteRanges(
            pack.writeRanges.takeIf { it.isNotEmpty() }?.flatMap { listOf(it.first, it.last) }?.toLongArray())
        val dir = packDir.absolutePath.replace('\\', '/')
        pack.scriptFile?.let { File(packDir, it).readText() }?.let { source ->
            scriptActive = LuaScript.load(source, dir)
            if (!scriptActive) System.err.println("${pack.id}: ${LuaScript.lastError()}")
            else {
                unsupported = LuaScript.probe()
                if (unsupported != null) { scriptActive = false; LuaScript.unload(); return null }
                LuaScript.setUi(ui)
                uiChanged = false
            }
        }
        val gameScript = pack.gameScriptFile?.let { runCatching { File(packDir, it).readText() }.getOrNull() } ?: return null
        if (!NativeCore.loadGameScript(gameScript, dir)) {
            System.err.println("${pack.id}: ${NativeCore.lastGameError()}")
            return null
        }
        frameHook = NativeCore.gameHas("frame")
        wideHook = NativeCore.gameHas("wide")
        return gameScript to dir
    }

    private fun mayWrite(access: WriteAccess) = GameScriptAccess.mayWrite(access) {
        if (!safetyState) return@mayWrite true
        safetyState = false
        writeState(statePath(BEFORE_PACK)).also { if (!it) writeAccess = WriteAccess.NONE }
    }

    /** After each frame: the pack's game.lua, which may change the game once the player has allowed it. */
    private fun runGameScript() {
        if (!frameHook) return
        val access = GameScriptAccess.effective(writeAccess, hardcore)
        if (GameScriptAccess.needsConsent(access, hasFrameHook = true, alreadyAsked = consentAsked)) { consentAsked = true; onConsentNeeded() }
        val width = NativeCore.videoWidth()
        val height = NativeCore.videoHeight()
        NativeCore.gameFrame(NativeCore.frameCounter(), width, height,
            ((width - WideView.FRAME_WIDTH) / 2).coerceAtLeast(0), ((height - WideView.FRAME_HEIGHT) / 2).coerceAtLeast(0), mayWrite(access))
    }

    /** The size of picture the core should draw: wider while there is a world to show beside the game's own, and room for it. */
    private fun applyWide() {
        if (!canWiden) return
        val mode = if (wideFits) wideMode else WideMode.OFF
        if (console == Console.SNES || console == Console.NES) {
            val wanted = WideSize(if (mode == WideMode.OFF) console.frameWidth else WideView.tvWidthFor(room.width, room.height), console.frameHeight)
            if (wanted != wideShown) NativeCore.setWide(wanted.width, wanted.height)
            wideShown = wanted
            return
        }
        val target = WideView.wantedSize(mode, true, room.width, room.height, false)
        if (target == WideView.OFF) wideFallback.reset()
        else wideFallback.step(NativeCore.wideShown(), NativeCore.wideCoverage(), NativeCore.wideMatch())
        if (target != wideProbed) {
            wideProbed = target
            if (target == WideView.OFF) NativeCore.setWideProbe(0, 0) else NativeCore.setWideProbe(target.width, target.height)
        }
        val wanted = if (wideFallback.active) WideView.OFF else target
        if (wanted == wideShown) return
        wideShown = wanted
        NativeCore.setWide(wanted.width, wanted.height)
    }

    private fun companion() {
        val pack = pack ?: return
        val due = snapshotWanted
        if (due) {
            snapshotWanted = false
            if (uiChanged && scriptActive) { uiChanged = false; LuaScript.setUi(ui) }
            val access = GameScriptAccess.effective(writeAccess, hardcore)
            while (scriptActive) {
                if (access == WriteAccess.ASK) {
                    // The pack may change the game: nothing runs until the player has answered.
                    if (calls.isNotEmpty() && !consentAsked) { consentAsked = true; onConsentNeeded() }
                    break
                }
                val (name, args) = calls.poll() ?: break
                LuaScript.call(name, args, mayWrite(access))?.let(onActionResult)
            }
        }
        if (++framesSinceSnapshot < (60 / pack.tickHz).coerceAtLeast(1) && !due) return
        framesSinceSnapshot = 0
        val pending = CompanionSnapshot.gather(pack, NativeCoreMemoryReader, NativeCore.frameCounter(), scriptActive,
            WideState(wideMode, wideHook), ambientAvailable = false, writePermission = writePermission, unsupported = unsupported)
        snapshot = retained.accept(pending.finish())
    }

    private fun tellSnapshot() {
        snapshot?.let(onSnapshot)
        snapshot = null
    }

    companion object {
        const val UNDO_SAVE = "undo-save"
        const val UNDO_LOAD = "undo-load"
        const val BEFORE_PACK = "before-pack"
        /** What the phone app's quick save button on the screen saves to. */
        const val TOUCH = "0"
        /** Where the game was left, with Auto save. */
        const val AUTO = "auto"

        /** A state, its picture and its achievements' progress. */
        private val STATE_FILES = listOf("", ".png", ".ra")

        private const val CATCH_UP_FRAMES = 4
        /** The frames the companion's news waits for a picture to go with. */
        private const val MOST_HELD = 6

        /** The PSP's and N64's emulators need more than Java's own. */
        private const val STACK_BYTES = 16L shl 20

        /** Which core the game needs; before anything touches [NativeCore]. */
        fun prepare(game: Game) {
            Console.current = game.platform.console
            // A PC has the power for the better of the two.
            PsxEmulator.default = PsxEmulator.SWANSTATION
        }
    }
}
