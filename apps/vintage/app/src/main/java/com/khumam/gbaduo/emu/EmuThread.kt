package com.khumam.gbaduo.emu

import android.os.Process
import android.util.Log
import com.khumam.gbaduo.BuildConfig
import com.khumam.gbaduo.debug.BridgeProtocol
import com.khumam.gbaduo.debug.StudioConnection
import com.khumam.gbaduo.debug.StudioMemory
import com.khumam.gbaduo.companion.CompanionSnapshot
import com.khumam.gbaduo.companion.LuaScript
import com.khumam.gbaduo.companion.NativeCoreMemoryReader
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.companion.PackVariant
import com.khumam.gbaduo.companion.RomVersion
import com.khumam.gbaduo.companion.WideMode
import com.khumam.gbaduo.companion.WideState
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.UUID
import org.json.JSONObject
import com.khumam.gbaduo.achievements.RetroAchievements
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * A DS, PS1, N64 or PSP game as the core opens it: the ROM or disc at [path] (see RomMount, DiscMount), the folder with the
 * player's own BIOS ([systemDir], see DsBios, Bios) and the game's identity ([serial], a PS1 disc's; [crc32], 0 has
 * the DS core work it out). [pspSaves]: a PSP game's memory stick, null for the others.
 */
data class GameDisc(val path: String, val systemDir: String, val serial: String, val crc32: Long,
                    val pspSaves: com.khumam.gbaduo.psp.PspSaves? = null)

/**
 * Owns the native core for one play session. Runs frames paced to the game's
 * own rate (or faster under fast-forward) on its own thread.
 */
class EmuThread(
    /** The ROM for GBA, SNES and NES; null for a DS or PS1 game, which the core opens from [disc]. */
    romBytes: ByteArray?,
    /** A DS or PS1 game; null for the others. */
    private val disc: GameDisc?,
    private val savePath: String,
    private val gameView: GameView,
    private val audioOut: AudioOut,
    private val input: InputMapper,
    /** Where the DS screen that isn't the main one is drawn ([gameView] draws the main one: see [mainScreen]). */
    private val secondView: GameView? = null,
) : Thread("gbaduo-emu") {

    /** The console this session plays. */
    private val console = Console.current

    /** Both DS screens to draw (the main one and the other); the other consoles have one picture. */
    private val dsScreens = console == Console.NDS
    private val frameCamera = FloatArray(CAMERA_VALUES)  // N64: each picture's camera, for 3D smoothing
    private var postedSerial = -1                         // N64 and PSP: the picture last posted (NativeCore.pictureSerial)

    /**
     * Which DS screen [gameView] shows ([NativeCore.TOP_SCREEN] or [NativeCore.BOTTOM_SCREEN]); [secondView] and
     * [pipView] show the other. Any thread: the views swap pictures at the next frame, nothing is re-laid out.
     */
    @Volatile var mainScreen = NativeCore.TOP_SCREEN

    /** A small extra view of the second screen (picture in picture), or null. Any thread. */
    @Volatile var pipView: GameView? = null
    private var shownMain = -1
    private var shownPip: GameView? = null

    @Volatile private var running = false
    private val frameHint = FrameHint(gameView.context)
    private val coreSession = CoreSession()
    @Volatile var paused = false
    @Volatile var ffMultiplier = 2

    /**
     * The game speed setting: 1.0 is the console's own speed, up to 2.0. On all the time, and fast-forward multiplies
     * it. Ignored in hardcore, and while rewinding.
     */
    @Volatile var gameSpeed = 1.0
    /** Initialized from this edition's saved Studio setting before the session starts. */
    @Volatile var studioConnectionEnabled = false

    /** Hardcore mode: no fast-forward, no rewind, no save or load states, no writes to the game. Set before [start]. */
    @Volatile var hardcore = false

    /** Rewind for this game (Settings); null or off records nothing. Ignored in hardcore. Set before [start]. */
    @Volatile var rewind: RewindSettings? = null
    private var rewinder: Rewinder? = null

    /** The rewind screen's history; null when rewind is off or set to hold. */
    private var timeline: RewindTimeline<RewindPicture>? = null
    private val pendingRewind = ConcurrentLinkedQueue<() -> Unit>()

    /** DS: the moment picked on the rewind screen, shown on the screens it doesn't cover; null shows the game. */
    @Volatile var rewindPreview: RewindPicture? = null
    private var shownPreview: RewindPicture? = null
    private var previewBuffer: java.nio.ByteBuffer? = null

    /** This game's cheats, from the quick menu's Cheats screen; never applied in hardcore. */
    val cheats = com.khumam.gbaduo.cheats.CheatSession(
        undone = { console == Console.N64 && com.khumam.gbaduo.n64.SixtyFps.isCheat(it) })

    /** N64: the 60 fps patch's switch; null on other consoles. Set before [start]. */
    @Volatile var sixtyFps: com.khumam.gbaduo.n64.SixtyFpsSession? = null

    /** Whether the frames shown now are rewound ones (the rewind button is held and rewind is on). */
    @Volatile var rewinding = false
        private set

    /** One emulated frame's time; set from the game's own rate (NTSC or PAL) once it is loaded. */
    @Volatile private var frameNanos = (1_000_000_000.0 / 59.7275).toLong()

    /** Only until the core has its own copy: a whole ROM (up to 32 MB) shouldn't be held twice. */
    @Volatile private var romBytes: ByteArray? = romBytes

    private enum class StateKind { NORMAL, UNDO_SAVE, UNDO_LOAD }
    private data class StateRequest(val path: String, val save: Boolean, val finished: ((Boolean) -> Unit)?, val kind: StateKind = StateKind.NORMAL)
    private val pendingSaveState = java.util.concurrent.atomic.AtomicReference<StateRequest?>(null)
    @Volatile var lastStateResult: Boolean? = null

    @Volatile var loaded = false
        private set

    /** Set by PlayerActivity once a pack is assigned; null means no companion data to compute. */
    @Volatile var activePack: PackManifest? = null

    /** Must be set alongside [activePack] — where its `manifest.scriptFile` (if any) lives. */
    @Volatile var activePackDir: File? = null

    /** Called on the snapshot worker thread (not the main thread, not the emu thread) with each new snapshot, in order. */
    @Volatile var onSnapshot: ((Map<String, Any?>) -> Unit)? = null

    /** Called on the emu thread with what a script action returned (UI actions for the companion screen). */
    @Volatile var onActionResult: ((Any?) -> Unit)? = null

    /** Whether the active pack's actions may change the game's memory (`mem.write*`). */
    enum class WriteAccess {
        /** No: the pack doesn't ask, the setting is off, or the player said no. Writes are refused. */
        NONE,

        /** Yes: the player allowed this pack for this game. */
        ALLOWED,

        /** Not decided yet: the next action waits while [onWriteConsentNeeded] asks the player. */
        ASK,
    }

    /** The Wide view mode the player chose for this game (it also needs the pack's game.lua to define `wide()`). */
    @Volatile var wideMode = WideMode.OFF

    /** Ambient for this game, here so the companion screen's button shows its state. */
    @Volatile var ambientOn = false

    /** What the pack's permission button shows (see WritePermissionControl); set by PlayerActivity. */
    @Volatile var writePermission = com.khumam.gbaduo.companion.WritePermission.NONE
    private var lightingRequested = false
    private val lookValues = FloatArray(AmbientLook.FIELDS)
    private var look: AmbientLook? = null
    private var lookCheckedAt = Long.MIN_VALUE / 2

    /** The active pack's game.lua defines `ambient()`: it has a look for Ambient. Set on the emu thread. */
    @Volatile var ambientAvailable = false
        private set
    private val world = IntArray(2)

    /** The active pack's game.lua defines `wide()`: Wide view can be turned on. Set on the emu thread. */
    @Volatile var wideAvailable = false
        private set

    /** Set by PlayerActivity with the pack; see [answerWriteConsent]. */
    @Volatile var writeAccess = WriteAccess.NONE

    /**
     * Called on this thread, once, when an action is waiting for the player to allow
     * (or refuse) writes. Answer with [answerWriteConsent]; until then actions stay queued.
     */
    @Volatile var onWriteConsentNeeded: (() -> Unit)? = null

    @Volatile private var consentAsked = false

    /** A save state to write right before the first allowed action runs (see [answerWriteConsent]). */
    @Volatile private var safetyStatePath: String? = null

    /**
     * Called on this thread when the game's save data may have changed on disk: the
     * save file's size or time changed (checked every [SAVE_CHECK_FRAMES]), or a save
     * state was written. Used to copy saves out to the save folder.
     */
    @Volatile var onSaveDataChanged: (() -> Unit)? = null

    /** Called on this thread as it ends, after the core is unloaded (its save written): every time, even after a failure. */
    @Volatile var onStopped: (() -> Unit)? = null

    /** Where Auto save writes the state when the game stops or leaves the screen; null is off. Ignored in hardcore. */
    @Volatile var autoSavePath: String? = null

    /** A state loaded once as the game starts (Auto load); null or missing file is a normal start. Ignored in hardcore. */
    @Volatile var autoLoadPath: String? = null

    @Volatile private var autoSaveRequested = false

    /** Thread-safe; writes [autoSavePath] on the emu thread, even while paused. */
    fun requestAutoSave() {
        if (autoSavePath != null) autoSaveRequested = true
    }

    private val writeRequests = java.util.concurrent.ConcurrentLinkedQueue<java.util.concurrent.CountDownLatch>()

    /**
     * Blocking, not on this thread: brings the files up to date with the game, also while it is paused: its save, a PSP
     * game's save zip and, with Auto save, the state it can go on from. False when the game didn't get to it.
     */
    fun writeSaves(seconds: Long): Boolean {
        if (!loaded) return true // nothing of it is only in memory yet
        val written = java.util.concurrent.CountDownLatch(1)
        writeRequests += written
        return written.await(seconds, java.util.concurrent.TimeUnit.SECONDS) || !isAlive
    }

    private fun serviceWriteRequests() {
        while (true) {
            val written = writeRequests.poll() ?: return
            NativeCore.flushSave()
            writeAutoState()
            disc?.pspSaves?.let { saves ->
                // On the thread that has them to itself.
                runCatching { saveWorker.submit { saves.pack() }.get() }.onFailure { Log.w(TAG, "PSP saves not packed", it) }
            }
            written.countDown()
        }
    }

    /** [shutdown] without Auto save's state: the game's files are about to be replaced. */
    fun shutdownUnsaved() {
        autoSavePath = null
        shutdown()
    }

    /** Frames the core has run since the game started, fast-forwarded ones included; read by the performance overlay. */
    @Volatile var framesRun = 0L
        private set

    private val saveFile = File(savePath)
    private var saveSeen = 0L to 0L
    private val saveWorker by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "gbaduo-psp-saves") } }
    private val savesPacking = java.util.concurrent.atomic.AtomicBoolean(false)
    private var framesSinceSaveCheck = 0

    private var framesSinceSnapshot = 0
    private var scriptLoadedForPack: PackManifest? = null
    private var scriptActive = false
    /** Non-null when the pack's `probe()` turned this ROM down: why (maybe ""). Its scripts then stay unloaded. */
    private var unsupportedReason: String? = null

    private var gameScriptLoadedForPack: PackManifest? = null
    private var gameFrameHook = false
    private var gameWideHook = false
    private var wideRequested = WideView.OFF
    private val wideFallback = WideFallback()
    private var wideFellBack = false
    private var wideProbed = WideView.OFF
    private var gameErrorLogCountdown = 0

    @Volatile private var uiState: Map<String, Any?> = emptyMap()
    @Volatile private var uiStateChanged = true
    @Volatile private var snapshotRequested = false
    private val pendingCalls = ConcurrentLinkedQueue<Pair<String, List<Any?>>>()
    private val debugSession = UUID.randomUUID().toString()
    private var debugGameCode = ""
    private var debugCrc = ""
    private var debugPlatform = ""
    @Volatile private var latestDebugData: Map<String, Any?>? = null
    @Volatile private var latestDebugFrame: Long? = null
    private val retainedScriptSnapshot = com.khumam.gbaduo.companion.RetainedScriptSnapshot()
    private var effectiveInputKeys = 0
    private var navigatorTarget = 0
    private val studioConnection = StudioConnection(object : BridgeProtocol.Backend {
        override fun info() = JSONObject().put("sessionId", debugSession)
            .put("gameCode", debugGameCode).put("crc32", debugCrc)
            .put("platform", debugPlatform)
            .put("frame", NativeCore.frameCounter()).put("paused", paused)
            .put("packId", activePack?.id ?: JSONObject.NULL)
            .put("dataFrame", latestDebugFrame ?: JSONObject.NULL)
            .put("inputKeys", input.peekKeys()).put("fastForward", input.fastForward())
            .put("effectiveInputKeys", effectiveInputKeys).put("cursorNavigation", navigatorTarget)
        override fun read(address: Long, length: Int) = NativeCore.readRam(address, length)
        override fun romSize() = StudioMemory.romSize()
        override fun inspect(address: Long, length: Int) = StudioMemory.read(address, length)
        override fun data() = latestDebugData?.let { JSONObject(it) }
    })

    override fun run() {
        // Above the UI and companion work: on a device with two fast cores this keeps the frame loop (and the speaker it
        // feeds) from being pushed onto a slow core or behind other threads. Same level Android gives display work.
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY) }
        try {
            coreSession.runExclusive { play() }
        } finally {
            snapshotWorker.shutdown() // a snapshot already queued still reaches the screen
            finishPspSaves()
            onStopped?.invoke()
        }
    }

    private fun play() {
        loaded = loadCore()
        if (!loaded) return
        saveSeen = saveFile.length() to saveFile.lastModified()
        RetroAchievements.gameStarted()

        // Cache the platform before Wide view changes the GBA output width.
        NativeCore.frameRate().takeIf { it in 30.0..120.0 }?.let { frameNanos = (1_000_000_000.0 / it).toLong() }
        FrameStats.label = Console.current.label
        debugPlatform = when (Console.current) {
            Console.GBA -> if (NativeCore.videoWidth() == WideView.FRAME_WIDTH) "gba" else "gb"
            else -> Console.current.id
        }
        debugGameCode = NativeCore.gameCode().removePrefix("AGB-")
        debugCrc = "%08X".format(NativeCore.crc32())
        val romCrc = NativeCore.crc32()
        var inputPack: PackManifest? = null
        var cursorNavigator: FeMapCursorNavigator? = null
        val buttonInput = CompanionButtonInput()

        try {
        gameView.setVideoSize(NativeCore.videoWidth(), NativeCore.videoHeight())
        secondView?.setVideoSize(NativeCore.videoWidth(), NativeCore.videoHeight())
        if (dsScreens) routeScreens() else { gameView.frameBuffer = NativeCore.videoBuffer() }
        audioOut.start()
        running = true
        loadAutoState()
        // A DS state is ~19 MB: one point every DS_REWIND_FRAMES at most, added to the history on a worker thread, and
        // every frame's picture kept besides, so the rewind goes back one frame at a time (see nds/rewind_jni.c).
        val bigStates = console == Console.N64 || (console == Console.PSX && NativeCore.psxOnSwanStation())
        rewinder = if (dsScreens) {
            Rewinder.start(rewind?.let { it.copy(granularity = it.granularity.coerceAtLeast(DS_REWIND_FRAMES)) }, hardcore,
                pictures = true, pictureStep = rewind?.granularity ?: 1)
        } else if (bigStates) {
            // An N64 state is ~16 MB and saving one took ~5 ms: one every N64_REWIND_FRAMES at most, not every frame.
            // SwanStation's are ~12 MB, and come back from the GPU.
            Rewinder.start(rewind?.let { it.copy(granularity = it.granularity.coerceAtLeast(N64_REWIND_FRAMES)) }, hardcore)
        } else Rewinder.start(rewind, hardcore)
        timeline = RewindTimeline.start(rewind, hardcore, console, RewindPicture::take, RewindPicture::bytes,
            bigStates = dsScreens || bigStates)
        val emuTid = Process.myTid()
        var hintThreadsCheckedAt = Long.MIN_VALUE / 2
        var hintThreads = intArrayOf(emuTid)

        var nextFrameAt = System.nanoTime()
        var audioPaused = false
        while (running && !coreSession.stopped) {
            val workStart = System.nanoTime()
            studioConnection.service(studioConnectionEnabled)
            if (autoSaveRequested) writeAutoState()
            serviceWriteRequests()
            val pack = activePack
            if (pack !== inputPack) {
                cursorNavigator?.cancel()
                buttonInput.cancel()
                NativeCore.takeScriptFocusUnit()
                NativeCore.takeScriptButtons()
                inputPack = pack
                cursorNavigator = CompanionCursorProfile.resolve(pack, debugGameCode, romCrc)?.let {
                    FeMapCursorNavigator(NativeCore::rawRead8, NativeCore::rawRead16, NativeCore::rawRead32, it)
                }
            }
            RetroAchievements.serviceCommands()
            cheats.service(hardcore)
            sixtyFps?.service(framesRun)
            serviceRewindScreen()
            if (paused) {
                if (!audioPaused) {
                    audioPaused = true
                    audioOut.pause() // what is queued waits for the game instead of playing on after it stopped
                }
                cursorNavigator?.cancel()
                buttonInput.cancel()
                // Taps on the companion screen still get their data while the game is paused.
                if (snapshotRequested) serviceCompanion(activePack)
                NativeCore.takeScriptFocusUnit() // discard taps made while paused
                NativeCore.takeScriptButtons()
                RetroAchievements.paused()
                Thread.sleep(16)
                nextFrameAt = System.nanoTime()
                continue
            }
            if (audioPaused) {
                audioPaused = false
                audioOut.resume()
            }
            val changingState = pendingSaveState.get() != null || resetRequested
            if (changingState) { cursorNavigator?.cancel(); buttonInput.cancel(); retainedScriptSnapshot.clear() }
            servicePendingReset()
            servicePendingDisc()
            servicePendingStateRequest()
            val focusUnit = NativeCore.takeScriptFocusUnit()
            val buttons = NativeCore.takeScriptButtons()
            if (!changingState && pack === scriptLoadedForPack && pack?.matches(debugGameCode, romCrc) == true) {
                if (focusUnit != 0) { buttonInput.cancel(); cursorNavigator?.focus(focusUnit, true) }
                if (buttons != 0) { cursorNavigator?.cancel(); buttonInput.request(buttons) }
            }

            val rewindNow = rewinder != null && !changingState && input.rewind()
            if (rewindNow != rewinding) {
                rewinding = rewindNow
                if (rewindNow) { cursorNavigator?.cancel(); buttonInput.cancel(); retainedScriptSnapshot.clear() }
                else rewinder?.resume(apply = !changingState)
            }
            val fastForward = input.fastForward()
            val speed = if (fastForward && !hardcore && !rewindNow) ffMultiplier.coerceAtLeast(2) else 1
            val tempo = if (hardcore || rewindNow) 1.0 else gameSpeed
            val passNanos = (frameNanos / tempo).toLong()

            applyWide()
            applyLighting()
            // DS fast-forward: only the last frame of the pass is shown, so the others skip the GPU read of their
            // picture (rewind keeps every frame's picture, so not while it records them).
            // The N64's and PSP's pictures are read back from the GPU too.
            val skipPictures = (dsScreens || console.drawnByGpu) && speed > 1 && rewinder?.pictures != true
            repeat(speed) { frameInPass ->
                if (rewindNow && rewinder?.pictures == true) {
                    // DS: the picture one frame back; the game itself waits at the newest frame until let go.
                    rewinder?.stepBack()
                    return@repeat
                }
                if (rewindNow) {
                    // Load the previous point, then run one frame from it so the picture shows it. That frame is
                    // not recorded, and neither game.lua nor achievements see it: only played frames count.
                    val step = rewinder?.stepBack()
                    if (step == Rewinder.EMPTY || step == Rewinder.HOLD) return@repeat // nothing to load: hold still
                    NativeCore.runFrame(0)
                    framesRun++
                    // A PS1 game drawing at 30 fps shows a new picture every other frame. Loading a point and
                    // running one frame could land on the frame without one every time, and the picture froze
                    // for the whole rewind: run on to the frame that has it.
                    if (console == Console.PSX || console == Console.N64) {
                        var extra = 0
                        while (!NativeCore.framePresented() && extra < PSX_REWIND_EXTRA_FRAMES) { NativeCore.runFrame(0); framesRun++; extra++ }
                    }
                    audioOut.pump(1)
                    return@repeat
                }
                val physical = input.keys()
                val effective = if (buttonInput.active) buttonInput.keys(physical) else cursorNavigator?.keys(physical) ?: physical
                if (BuildConfig.DEBUG && effective != effectiveInputKeys) android.util.Log.d("GbaDuoInput", "frame=" + NativeCore.frameCounter() + " physical=" + physical + " effective=" + effective + " target=" + (cursorNavigator?.activeTarget ?: 0) + " ff=" + input.fastForward())
                effectiveInputKeys = effective; navigatorTarget = cursorNavigator?.activeTarget ?: 0
                val coreStart = System.nanoTime()
                if (skipPictures && frameInPass < speed - 1) NativeCore.skipNextReadback()
                NativeCore.runFrame(effective)
                FrameStats.core(System.nanoTime() - coreStart)
                framesRun++
                runGameFrame()
                RetroAchievements.frame()
                audioOut.pump(speed, tempo)
                val rewindStart = System.nanoTime()
                rewinder?.afterFrame()
                timeline?.afterFrame()
                FrameStats.rewind(System.nanoTime() - rewindStart)
            }
            if (lightingRequested) {
                NativeCore.layerWorld(world)
                gameView.setWorld(world[0], world[1])
            }
            val pictureWidth = NativeCore.frameWidth()
            val pictureHeight = NativeCore.frameHeight()
            val pictureStart = System.nanoTime()
            // N64 and PSP: a game at 20 or 30 fps shows each picture for several frames; the repeats (and frames whose picture
            // is still on its way back from the GPU) aren't copied and posted again.
            val serial = if (console.drawnByGpu) NativeCore.pictureSerial() else 0
            if (!console.drawnByGpu || serial != postedSerial) {
                postedSerial = serial
                if (dsScreens) routeScreens()
                val camera = if (console == Console.N64 && gameView.wantsCamera) frameCamera.takeIf { NativeCore.frameCamera(it) != 0 } else null
                gameView.postFrame(pictureWidth, pictureHeight, camera, if (console.drawnByGpu) NativeCore.pictureAge() else 0)
                secondView?.postFrame(pictureWidth, pictureHeight)
                shownPip?.postFrame(pictureWidth, pictureHeight)
            } else gameView.frameRepeated()
            FrameStats.pictureOut(System.nanoTime() - pictureStart)

            serviceCompanion(activePack)
            checkSaveFile()

            // The core's helper threads come and go with the renderer setting: look again about once a second.
            if (framesRun - hintThreadsCheckedAt >= HINT_THREADS_EVERY_FRAMES) {
                hintThreadsCheckedAt = framesRun
                hintThreads = if (dsScreens || console == Console.PSP) intArrayOf(emuTid) + NativeCore.workerThreads() else intArrayOf(emuTid)
            }
            frameHint.update(hintThreads, passNanos)
            val work = System.nanoTime() - workStart
            frameHint.report(work)
            FrameStats.work(work, passNanos)

            // One pass runs [speed] frames (one picture shown) in one frame's time: fast-forward is [speed] times as
            // fast. Each pass used to get 1/speed of a frame too, which made 2x run at 4x and its sound break up.
            nextFrameAt += passNanos
            val now = System.nanoTime()
            val behind = now - nextFrameAt
            if (behind > 0 && (!console.drawnByGpu || behind > CATCH_UP_FRAMES * passNanos)) {
                nextFrameAt = now
            } else {
                // N64 and PSP: a frame that ran long (the GPU busy, a hitch in the system) is made up by the next ones, as long
                // as it is less than [CATCH_UP_FRAMES] behind: dropping the lost time made the game a little slow
                // after each hitch and the sound ran dry. They still get 4/5 of a frame each, so making up is at most
                // 1.25x, not a burst of frames as fast as they run (which showed as the game speeding up).
                val wakeAt = if (behind > 0) workStart + passNanos * 4 / 5 else nextFrameAt
                val sleepNanos = wakeAt - now
                if (sleepNanos > 0) Thread.sleep(sleepNanos / 1_000_000, (sleepNanos % 1_000_000).toInt())
            }
        }

        writeAutoState() // before the core is unloaded
        } finally {
            frameHint.close()
            studioConnection.close()
            LuaScript.unload()
            NativeCore.unloadGameScript()
            RetroAchievements.gameStopped()
            audioOut.stop()
            rewinder?.stop() // its history is made of this core's states
            rewinder = null
            timeline?.stop()
            timeline = null
            runRewindRequests() // answered with nothing: the game is over
            sixtyFps?.stopped()
            NativeCore.unload()
            loaded = false
        }
    }

    /**
     * Between frames: while Ambient is on, the pack's look (game.lua's `ambient()`, asked again every
     * [LOOK_EVERY_FRAMES] so it can follow the place), and the layer probe whenever that look's light needs depth.
     */
    private fun applyLighting() {
        if (ambientOn && ambientAvailable) {
            if (framesRun - lookCheckedAt >= LOOK_EVERY_FRAMES) {
                lookCheckedAt = framesRun
                when (NativeCore.gameAmbient(lookValues)) {
                    1 -> AmbientLook(lookValues.copyOf()).let { if (it != look) { look = it; gameView.setLook(it) } }
                    0 -> if (look != null) { look = null; gameView.setLook(null) }
                    // -1, an error: the last good look stays (five in a row switch game.lua off)
                }
            }
        } else if (look != null) {
            look = null
            gameView.setLook(null)
        }
        val wanted = look?.needsDepth == true
        if (wanted == lightingRequested) return
        lightingRequested = wanted
        gameView.setDepthLighting(NativeCore.setLayerDepth(wanted))
    }

    /** The core writes the save file itself shortly after the game saves (the DS's a second after); notice when it has. */
    private fun checkSaveFile() {
        if (++framesSinceSaveCheck < SAVE_CHECK_FRAMES) return
        framesSinceSaveCheck = 0
        packPspSaves()
        val now = saveFile.length() to saveFile.lastModified()
        if (now != saveSeen) {
            saveSeen = now
            onSaveDataChanged?.invoke()
        }
    }

    /** PSP: a zip of the game's save folders is what the rest of the app knows as its save file (see PspSaves). */
    private fun packPspSaves() {
        val saves = disc?.pspSaves ?: return
        if (!savesPacking.compareAndSet(false, true)) return // still at the last one
        saveWorker.execute {
            try { saves.packWhenSettled() } catch (e: java.io.IOException) { Log.w(TAG, "PSP saves not packed", e) }
            finally { savesPacking.set(false) }
        }
    }

    /** The core is unloaded: whatever it saved last, at once. */
    private fun finishPspSaves() {
        val saves = disc?.pspSaves ?: return
        saveWorker.shutdown()
        saveWorker.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)
        try { saves.pack() } catch (e: java.io.IOException) { Log.w(TAG, "PSP saves not packed", e) }
    }

    /** The game's frames a second. Any thread. */
    val framesPerSecond: Float get() = 1_000_000_000f / frameNanos

    /** Thread-safe, with the game paused: the moments the rewind screen offers (see [RewindTimeline.shots]), on this thread. */
    fun requestRewindShots(ready: (List<RewindShot<RewindPicture>>?) -> Unit) {
        pendingRewind += { ready(timeline?.shots()) }
    }

    /** Thread-safe: goes back to a moment from [requestRewindShots]; [finished] gets the outcome on this thread. */
    fun requestRewindTo(shot: RewindShot<RewindPicture>, finished: (Boolean) -> Unit) {
        pendingRewind += {
            val ok = timeline?.goTo(shot) == true
            if (ok) retainedScriptSnapshot.clear()
            finished(ok)
        }
    }

    private fun runRewindRequests() {
        while (true) (pendingRewind.poll() ?: return)()
    }

    private fun serviceRewindScreen() {
        runRewindRequests()
        val preview = rewindPreview
        if (preview === shownPreview) return
        shownPreview = preview
        if (!dsScreens) return
        val views = listOfNotNull(secondView, pipView)
        if (preview == null) {
            shownMain = -1 // the views get the game's own pictures back
            routeScreens()
            if (paused) views.forEach { it.postFrame(NativeCore.frameWidth(), NativeCore.frameHeight()) }
            return
        }
        val picture = preview.screen(1 - mainScreen)
        val buffer = previewBuffer?.takeIf { it.capacity() >= picture.width * picture.height * 4 }
            ?: java.nio.ByteBuffer.allocateDirect(picture.width * picture.height * 4).also { previewBuffer = it }
        RewindPicture.fill(picture, buffer)
        views.forEach { it.frameBuffer = buffer; it.postFrame(picture.width, picture.height) }
    }

    /** Points each view at the screen it shows now ([mainScreen], [pipView]); a no-op when nothing changed. */
    private fun routeScreens() {
        val main = mainScreen
        val pip = pipView
        if (main == shownMain && pip === shownPip) return
        val other = 1 - main
        gameView.frameBuffer = NativeCore.screenBuffer(main)
        secondView?.frameBuffer = NativeCore.screenBuffer(other)
        pip?.setVideoSize(NativeCore.videoWidth(), NativeCore.videoHeight())
        pip?.frameBuffer = NativeCore.screenBuffer(other)
        shownMain = main
        shownPip = pip
    }

    /** In its own frame so nothing in [run] keeps the ROM reachable once the core has copied it. */
    private fun loadCore(): Boolean {
        disc?.let {
            return if (console == Console.PSX) NativeCore.loadDisc(it.path, savePath, it.systemDir, it.serial, it.crc32)
            else NativeCore.loadFile(it.path, it.pspSaves?.memoryStick?.path ?: savePath, it.systemDir, it.crc32)
        }
        val rom = romBytes ?: return false
        romBytes = null
        return NativeCore.load(rom, savePath)
    }

    /**
     * Hands UI state and queued taps to the pack's script, then builds a snapshot
     * every `tickHz`, or right away after a tap so the screen reacts quickly.
     */
    private fun serviceCompanion(pack: PackManifest?) {
        syncScriptForPack(pack)
        pack ?: return
        var due = false
        if (snapshotRequested) {
            snapshotRequested = false
            if (scriptActive) {
                if (uiStateChanged) {
                    uiStateChanged = false
                    LuaScript.setUi(uiState)
                }
                val access = GameScriptAccess.effective(writeAccess, hardcore)
                while (true) {
                    if (access == WriteAccess.ASK) {
                        // The pack may write: nothing runs until the player has answered.
                        if (pendingCalls.isNotEmpty() && !consentAsked) {
                            consentAsked = true
                            onWriteConsentNeeded?.invoke()
                        }
                        break
                    }
                    val (name, args) = pendingCalls.poll() ?: break
                    val mayWrite = GameScriptAccess.mayWrite(access, ::saveSafetyState)
                    val result = LuaScript.call(name, args, mayWrite)
                    if (result != null) {
                        onActionResult?.invoke(result)
                    } else {
                        LuaScript.lastError()?.let { Log.w(TAG, "actions.$name(): $it") }
                    }
                }
            } else {
                pendingCalls.clear()
            }
            due = true
        }
        framesSinceSnapshot++
        val interval = (60 / pack.tickHz).coerceAtLeast(1)
        // Automatic pack reads/Lua work share the emulation thread. Spread them out during physical cursor
        // movement, just like the UI draw, but never stop them: in a game where a direction is held most of the
        // time (walking), the companion still follows. Taps still run immediately.
        val directions = GbaKeys.UP or GbaKeys.DOWN or GbaKeys.LEFT or GbaKeys.RIGHT
        if (!due && input.peekKeys() and directions != 0 && framesSinceSnapshot < maxOf(interval, MOVING_SNAPSHOT_FRAMES)) return
        if (due || framesSinceSnapshot >= interval) {
            framesSinceSnapshot = 0
            val pending = CompanionSnapshot.gather(pack, NativeCoreMemoryReader, NativeCore.frameCounter(), scriptActive, WideState(wideMode, wideAvailable), ambientOn, ambientAvailable, writePermission, unsupportedReason)
            deliverSnapshot(pending)
        }
    }

    // Snapshots are finished (the script's JSON parsed) on one worker thread, newest first: a snapshot is the whole
    // screen's state, so one still waiting is replaced by a newer one rather than parsed for nothing.
    private val latestSnapshot = AtomicReference<CompanionSnapshot.Pending?>(null)
    private val snapshotWorker = Executors.newSingleThreadExecutor { task -> Thread(task, "gbaduo-snapshot").apply { isDaemon = true } }

    private fun deliverSnapshot(pending: CompanionSnapshot.Pending) {
        if (latestSnapshot.getAndSet(pending) != null) return // the worker's queued task will take this one
        runCatching {
            snapshotWorker.execute {
                val next = latestSnapshot.getAndSet(null) ?: return@execute
                val snapshot = runCatching { retainedScriptSnapshot.accept(next.finish()) }
                    .getOrElse { e -> Log.w(TAG, "snapshot: $e"); return@execute }
                latestDebugData = snapshot
                latestDebugFrame = (snapshot["_frameCounter"] as? Number)?.toLong()
                onSnapshot?.invoke(snapshot)
            }
        }.onFailure { latestSnapshot.set(null) } // shut down: the game is ending
    }

    /** Thread-safe: the next frame builds a fresh snapshot for the companion screen (a built-in value changed). */
    fun requestSnapshot() {
        snapshotRequested = true
    }

    /** Thread-safe: the companion screen's UI state changed (the script sees it as `ui`). */
    fun setUiState(state: Map<String, Any?>) {
        uiState = state
        uiStateChanged = true
        snapshotRequested = true
    }

    /**
     * Thread-safe: the player's answer to [onWriteConsentNeeded]; runs the actions that
     * were waiting. With [safetyState], a save state is written there first, on this
     * thread, before the pack's first write can happen (even while the game is paused).
     */
    fun answerWriteConsent(access: WriteAccess, safetyState: String? = null) {
        safetyStatePath = safetyState
        writeAccess = access
        consentAsked = false
        snapshotRequested = true
    }

    /** Thread-safe: queues a call to the script's `actions.<name>(args...)`, run before the next snapshot. */
    fun callAction(name: String, args: List<Any?>) {
        pendingCalls += name to args
        snapshotRequested = true
    }

    /** Loads/unloads the pack's Lua script (if any) exactly once per pack change, on this thread. */
    private fun syncScriptForPack(pack: PackManifest?) {
        if (pack === scriptLoadedForPack) return
        retainedScriptSnapshot.clear()
        scriptLoadedForPack = pack
        scriptActive = false
        unsupportedReason = null
        LuaScript.unload()

        // Before either script loads (game.lua comes after this): which of the pack's builds this ROM is.
        val variant = pack?.let { selectVariant(it) }
        NativeCore.setGameVariant(variant?.id)
        // The addresses the pack says it writes (manifest `writes`), enforced natively for both scripts.
        NativeCore.setWriteRanges(pack?.writeRanges?.takeIf { it.isNotEmpty() }?.flatMap { listOf(it.first, it.last) }?.toLongArray())
        if (pack != null && pack.variants.isNotEmpty()) Log.i(TAG, "pack '${pack.id}' variant: ${variant?.id ?: "none fits"}")

        val scriptFile = pack?.scriptFile ?: return
        val packDir = activePackDir ?: return
        val source = runCatching { File(packDir, scriptFile).readText() }.getOrNull() ?: return
        scriptActive = LuaScript.load(source, packDir.absolutePath)
        if (scriptActive) {
            val unsupported = LuaScript.probe()
            if (unsupported != null) {
                // Wrong region, revision or a patched ROM the pack can't read: show why, not garbage.
                Log.i(TAG, "pack '${pack.id}' does not support this ROM: $unsupported")
                unsupportedReason = unsupported
                scriptActive = false
                LuaScript.unload()
                return
            }
            // A fresh Lua state has no `ui` yet.
            uiStateChanged = false
            LuaScript.setUi(uiState)
        }
    }

    private fun selectVariant(pack: PackManifest): PackVariant? {
        if (pack.variants.isEmpty()) return null
        val code = NativeCore.gameCode()
        return pack.variantFor(code, RomVersion.of(code, NativeCore::rawRead8), NativeCore.crc32())
    }

    /** Loads/unloads the pack's game.lua (if any) once per pack change, on this thread. */
    private fun syncGameScriptForPack(pack: PackManifest?) {
        if (pack === gameScriptLoadedForPack) return
        gameScriptLoadedForPack = pack
        gameFrameHook = false
        gameWideHook = false
        wideAvailable = false
        ambientAvailable = false
        lookCheckedAt = Long.MIN_VALUE / 2
        NativeCore.unloadGameScript()

        // main.lua's probe() decides for the whole pack: no wide view or game hooks on a ROM it turned down.
        syncScriptForPack(pack)
        if (unsupportedReason != null) return
        val file = pack?.gameScriptFile ?: return
        val packDir = activePackDir ?: return
        val source = runCatching { File(packDir, file).readText() }.getOrNull() ?: return
        if (!NativeCore.loadGameScript(source, packDir.absolutePath)) {
            Log.w(TAG, "game.lua did not load: ${NativeCore.lastGameError()}")
            return
        }
        gameFrameHook = NativeCore.gameHas("frame")
        gameWideHook = NativeCore.gameHas("wide")
        ambientAvailable = NativeCore.gameHas("ambient")
        wideAvailable = gameWideHook
    }

    /**
     * Between frames: the picture size the core should draw. Wide only while the player has it on and
     * game.lua defines `wide()` and there is a world to show ([WideFallback]); otherwise the game's own 240x160. A wide picture is its own shape, so while it
     * is on the aspect ratio setting steps aside (square pixels, whatever Settings says).
     */
    private fun applyWide() {
        syncGameScriptForPack(activePack)
        val target = wideTarget()
        if (target == WideView.OFF) {
            wideFallback.reset()
        } else {
            wideFallback.step(NativeCore.wideShown(), NativeCore.wideCoverage(), NativeCore.wideMatch())
        }
        if (target != wideProbed) {
            wideProbed = target
            NativeCore.setWideProbe(if (target == WideView.OFF) 0 else target.width, if (target == WideView.OFF) 0 else target.height)
        }
        if (wideFallback.active != wideFellBack) {
            wideFellBack = wideFallback.active
            Log.i(TAG, "wide view ${if (wideFellBack) "fell back" else "back"}: shown=${NativeCore.wideShown()} coverage=${NativeCore.wideCoverage()} match=${NativeCore.wideMatch()}")
        }
        val wanted = if (wideFallback.active) WideView.OFF else target
        gameView.setSizeZoom(target != WideView.OFF)
        if (wanted == wideRequested) return
        wideRequested = wanted
        NativeCore.setWide(wanted.width, wanted.height)
        gameView.setVideoSize(NativeCore.videoWidth(), NativeCore.videoHeight())
        val wide = NativeCore.videoWidth() > Console.current.frameWidth || NativeCore.videoHeight() > Console.current.frameHeight
        gameView.setAspectOverride(if (wide) AspectRatio.ORIGINAL else null)
    }

    // [wideTarget]'s inputs last time; the size is worked out again only when one of them changes.
    private var wideKeyMode: WideMode? = null
    private var wideKeyHook = false
    private var wideKeyW = -1
    private var wideKeyH = -1
    private var wideKeyInteger = false
    private var wideKeyTarget = WideView.OFF

    /** [WideView.wantedSize] for now, without a new object every frame (its inputs change only with a setting). */
    private fun wideTarget(): WideSize {
        val mode = wideMode
        val w = gameView.surfaceWidth
        val h = gameView.surfaceHeight
        val integer = gameView.integerScaling
        if (mode != wideKeyMode || gameWideHook != wideKeyHook || w != wideKeyW || h != wideKeyH || integer != wideKeyInteger) {
            wideKeyMode = mode
            wideKeyHook = gameWideHook
            wideKeyW = w
            wideKeyH = h
            wideKeyInteger = integer
            wideKeyTarget = WideView.wantedSize(mode, gameWideHook, w, h, integer)
        }
        return wideKeyTarget
    }

    /** After each emulated frame: game.lua's `frame()`, which may change the game once the player has allowed it. */
    private fun runGameFrame() {
        syncGameScriptForPack(activePack)
        if (!gameFrameHook) return
        val access = GameScriptAccess.effective(writeAccess, hardcore)
        if (GameScriptAccess.needsConsent(access, hasFrameHook = true, alreadyAsked = consentAsked)) {
            consentAsked = true
            onWriteConsentNeeded?.invoke()
        }
        val mayWrite = GameScriptAccess.mayWrite(access, ::saveSafetyState)
        val width = NativeCore.videoWidth()
        val height = NativeCore.videoHeight()
        val left = ((width - GBA_FRAME_WIDTH) / 2).coerceAtLeast(0)
        val top = ((height - GBA_FRAME_HEIGHT) / 2).coerceAtLeast(0)
        if (!NativeCore.gameFrame(NativeCore.frameCounter(), width, height, left, top, mayWrite) && gameErrorLogCountdown-- <= 0) {
            gameErrorLogCountdown = GAME_ERROR_LOG_FRAMES
            Log.w(TAG, "game.lua frame(): ${NativeCore.lastGameError()}")
        }
    }

    private fun loadAutoState() {
        val path = autoLoadPath?.takeIf { !hardcore && File(it).isFile } ?: return
        // Achievement progress goes with it, so a run that needs the game to stay on (no reset) carries on.
        if (NativeCore.loadState(path)) RetroAchievements.loadProgress(path)
        else Log.w(TAG, "could not load the auto state")
    }

    /** Written beside the target and renamed over it, so a failed or interrupted write never leaves a half state. */
    private fun writeAutoState() {
        autoSaveRequested = false
        val path = autoSavePath?.takeIf { !hardcore } ?: return
        val target = File(path)
        val temp = File("$path.tmp")
        target.parentFile?.mkdirs()
        if (NativeCore.saveState(temp.absolutePath) && temp.renameTo(target)) {
            RetroAchievements.saveProgress(path)
            return
        }
        temp.delete()
        Log.w(TAG, "could not save the auto state")
    }

    private fun saveSafetyState(): Boolean {
        val path = safetyStatePath ?: return true
        safetyStatePath = null
        File(path).parentFile?.mkdirs()
        if (NativeCore.saveState(path)) {
            RetroAchievements.saveProgress(path)
            onSaveDataChanged?.invoke()
            return true
        }
        writeAccess = WriteAccess.NONE
        Log.w(TAG, "pack writes refused: could not create the safety state")
        return false
    }

    @Volatile private var resetRequested = false
    private val pendingDisc = java.util.concurrent.atomic.AtomicReference<Pair<Int, ((Boolean) -> Unit)?>?>(null)

    /** Thread-safe: puts disc [index] (0-based) in between frames, as a player swapping discs; [finished] gets the outcome. */
    fun requestDisc(index: Int, finished: ((Boolean) -> Unit)? = null) {
        pendingDisc.getAndSet(index to finished)?.second?.invoke(false)
    }

    private fun servicePendingDisc() {
        val (index, finished) = pendingDisc.getAndSet(null) ?: return
        finished?.invoke(disc != null && NativeCore.setDisc(index))
    }

    /** Thread-safe: restarts the game (a soft reset, like the console's reset button) between frames. */
    fun requestReset() {
        resetRequested = true
    }

    private fun servicePendingReset() {
        if (!resetRequested) return
        resetRequested = false
        NativeCore.reset()
        RetroAchievements.gameReset()
    }

    /** Thread-safe; services the request on the emu thread between frames. */
    fun requestState(path: String, save: Boolean, finished: ((Boolean) -> Unit)? = null) {
        pendingSaveState.getAndSet(StateRequest(path, save, finished))?.finished?.invoke(false)
    }

    /**
     * Undo save state: the state file the last save wrote over, and whether something was there before it
     * (the old one is kept as `undo-save.ss` beside it). Null when there is nothing to undo.
     */
    @Volatile private var undoSaveTarget: String? = null
    @Volatile private var undoSaveHadState = false

    /** Undo load state: the game as it was just before the last load (`undo-load.ss`). Null when there is nothing to undo. */
    @Volatile private var undoLoadPath: String? = null

    val canUndoSave: Boolean get() = undoSaveTarget != null
    val canUndoLoad: Boolean get() = undoLoadPath != null

    /** Thread-safe: puts back the state the last save state wrote over (or removes it if the slot was empty). */
    fun requestUndoSave(finished: ((Boolean) -> Unit)? = null) {
        pendingSaveState.getAndSet(StateRequest("", true, finished, StateKind.UNDO_SAVE))?.finished?.invoke(false)
    }

    /** Thread-safe: goes back to the game as it was just before the last load state. */
    fun requestUndoLoad(finished: ((Boolean) -> Unit)? = null) {
        pendingSaveState.getAndSet(StateRequest("", false, finished, StateKind.UNDO_LOAD))?.finished?.invoke(false)
    }

    /** A state and the files kept beside it: its picture and its achievement progress. */
    private fun stateFiles(path: String) = listOf("", ".png", ".ra").map { File(path + it) }

    private fun copyState(from: String, to: String): Boolean = runCatching {
        stateFiles(from).zip(stateFiles(to)).forEach { (source, target) ->
            if (source.exists()) source.copyTo(target, overwrite = true) else target.delete()
        }
        true
    }.onFailure { Log.w(TAG, "couldn't copy the state", it) }.getOrDefault(false)

    private fun undoSaveBackup(path: String) = File(File(path).parentFile, com.khumam.gbaduo.storage.GameStorage.UNDO_SAVE_NAME).path

    private fun undoSave(): Boolean {
        val target = undoSaveTarget ?: return false
        val backup = undoSaveBackup(target)
        val ok = if (undoSaveHadState) copyState(backup, target)
            else { stateFiles(target).forEach { it.delete() }; true }
        if (!ok) return false
        undoSaveTarget = null
        stateFiles(backup).forEach { it.delete() }
        onSaveDataChanged?.invoke()
        return true
    }

    private fun undoLoad(): Boolean {
        val path = undoLoadPath ?: return false
        if (!NativeCore.loadState(path)) return false
        RetroAchievements.loadProgress(path)
        undoLoadPath = null
        stateFiles(path).forEach { it.delete() }
        return true
    }

    private fun servicePendingStateRequest() {
        val request = pendingSaveState.getAndSet(null) ?: return
        if (hardcore) { // the menus and hotkeys already refuse; this is the backstop
            request.finished?.invoke(false)
            return
        }
        val (path, save, finished, kind) = request
        when (kind) {
            StateKind.UNDO_SAVE -> { finished?.invoke(undoSave()); return }
            StateKind.UNDO_LOAD -> { finished?.invoke(undoLoad()); return }
            StateKind.NORMAL -> Unit
        }
        if (save) {
            // Keep what this save writes over, so Undo save state can put it back.
            val had = File(path).exists()
            if (!had || copyState(path, undoSaveBackup(path))) {
                undoSaveTarget = path
                undoSaveHadState = had
            } else undoSaveTarget = null
        } else {
            // Keep the game as it is now, so Undo load state can come back to it.
            val undo = File(File(path).parentFile, com.khumam.gbaduo.storage.GameStorage.UNDO_LOAD_NAME).path
            if (NativeCore.saveState(undo)) {
                RetroAchievements.saveProgress(undo)
                undoLoadPath = undo
            }
        }
        lastStateResult = if (save) NativeCore.saveState(path) else NativeCore.loadState(path)
        if (lastStateResult == true) {
            if (save) {
                StatePicture.save(path)
                RetroAchievements.saveProgress(path)
            } else RetroAchievements.loadProgress(path)
        }
        if (save && lastStateResult == true) onSaveDataChanged?.invoke()
        finished?.invoke(lastStateResult == true)
    }

    fun shutdown() {
        coreSession.stop()
        running = false
        pendingSaveState.getAndSet(null)?.finished?.invoke(false)
    }

    private companion object {
        const val TAG = "EmuThread"

        /** About every 3 seconds. */
        const val SAVE_CHECK_FRAMES = 180

        /**
         * Rewind records a point at most this often on the DS (a state is ~19 MB). Letting go of rewind plays at most
         * this many frames again, to reach the frame on screen.
         */
        const val DS_REWIND_FRAMES = 20
        const val N64_REWIND_FRAMES = 4

        /** PS1: frames run past a rewind point at most, looking for one with a new picture. */
        const val PSX_REWIND_EXTRA_FRAMES = 3
        const val CATCH_UP_FRAMES = 4

        /** How often (in frames) the performance hint session's thread list is looked at again. */
        const val HINT_THREADS_EVERY_FRAMES = 60L

        /** Four times a second: the pack's look follows the place (indoors, a cave) without a call every frame. */
        const val LOOK_EVERY_FRAMES = 15

        /** game.lua errors are logged at most this often (5 seconds). */
        const val GAME_ERROR_LOG_FRAMES = 300

        /** While a direction is held, the companion still updates this often (frames): 4 times a second. */
        private const val MOVING_SNAPSHOT_FRAMES = 15
        val GBA_FRAME_WIDTH get() = Console.current.frameWidth
        val GBA_FRAME_HEIGHT get() = Console.current.frameHeight
    }
}
