package com.khumam.gbaduo.player

import com.khumam.gbaduo.controls.ControlPrefs
import com.khumam.gbaduo.psp.open
import com.khumam.gbaduo.storage.GameSettingsKeys

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import java.util.concurrent.atomic.AtomicReference
import com.khumam.gbaduo.R
import com.khumam.gbaduo.BuildConfig
import com.khumam.gbaduo.companion.android.CompanionOverlay
import com.khumam.gbaduo.achievements.AchievementIndicators
import com.khumam.gbaduo.achievements.AchievementPopups
import com.khumam.gbaduo.achievements.HardcoreMode
import com.khumam.gbaduo.achievements.RetroAchievements
import com.khumam.gbaduo.achievements.show
import com.khumam.gbaduo.companion.WideControl
import com.khumam.gbaduo.debug.StudioConnectionSettings
import com.khumam.gbaduo.companion.AmbientControl
import com.khumam.gbaduo.companion.WritePermission
import com.khumam.gbaduo.companion.WritePermissionControl
import com.khumam.gbaduo.companion.WideMode
import com.khumam.gbaduo.companion.CompanionActivity
import com.khumam.gbaduo.companion.CompanionBlankView
import com.khumam.gbaduo.companion.CompanionMode
import com.khumam.gbaduo.companion.CompanionController
import com.khumam.gbaduo.companion.CompanionPlacement
import com.khumam.gbaduo.companion.CompanionPresentation
import com.khumam.gbaduo.companion.CompanionSettings
import com.khumam.gbaduo.companion.PackFingerprint
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.companion.PackStore
import com.khumam.gbaduo.emu.AspectSettings
import com.khumam.gbaduo.emu.AudioOut
import com.khumam.gbaduo.emu.ColorSettings
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.EmuThread
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.emu.NativeLibs
import com.khumam.gbaduo.emu.GameDisc
import com.khumam.gbaduo.ds.DsBios
import com.khumam.gbaduo.ds.DsSettings
import com.khumam.gbaduo.ds.RomMount
import com.khumam.gbaduo.disc.Bios
import com.khumam.gbaduo.disc.DiscFiles
import com.khumam.gbaduo.disc.DiscMount
import com.khumam.gbaduo.disc.PsxEmulator
import com.khumam.gbaduo.disc.PsxSettings
import com.khumam.gbaduo.disc.PsxTextures
import com.khumam.gbaduo.emu.NativeDisc
import com.khumam.gbaduo.emu.GameView
import com.khumam.gbaduo.emu.InputMapper
import com.khumam.gbaduo.emu.PerfOverlaySettings
import com.khumam.gbaduo.emu.ScaleSettings
import com.khumam.gbaduo.emu.ShaderChoice
import com.khumam.gbaduo.emu.ShaderSettings
import com.khumam.gbaduo.emu.TiltShiftSettings
import com.khumam.gbaduo.library.GameTitle
import com.khumam.gbaduo.library.GameMarksStore
import com.khumam.gbaduo.library.RomArchive
import com.khumam.gbaduo.library.RomHeader
import com.khumam.gbaduo.library.RomIndex
import com.khumam.gbaduo.library.Platform
import com.khumam.gbaduo.companion.PreparedCompanion
import com.khumam.gbaduo.player.singlescreen.SingleScreenPlayerHost
import com.khumam.gbaduo.player.singlescreen.SingleScreenQuickActions
import com.khumam.gbaduo.player.singlescreen.SingleScreenWindows
import com.khumam.gbaduo.player.singlescreen.StartupTasks
import com.khumam.gbaduo.controls.TouchControlsSettings
import com.khumam.gbaduo.controls.HotkeyAction
import com.khumam.gbaduo.emu.KeyResult
import com.khumam.gbaduo.storage.GameStorage
import com.khumam.gbaduo.storage.LegacyMigration
import com.khumam.gbaduo.storage.SaveMirror
import java.io.File

class PlayerActivity : Activity() {

    private lateinit var input: InputMapper
    /** Controller axes as keys: an Xbox pad's d-pad hat and triggers, and the left stick as a d-pad. */
    private val padInput = com.khumam.gbaduo.controls.PadInput()
    /** The controller whose own setup [input] plays with; null is Any controller's. */
    private var activePad: String? = null

    /** Read once as the game starts; see [HardcoreMode]. */
    private val hardcore by lazy { HardcoreMode.enabled(this) }
    private lateinit var emu: EmuThread
    private lateinit var audioOut: AudioOut
    private var quickMenu: QuickMenu? = null
    private var hotkeys: HotkeyActions? = null
    private var playerNotes: PlayerNotes? = null
    private var rewindScreen: RewindScreen? = null
    private var companionScreen: CompanionController? = null
    private var companionPresentation: CompanionPresentation? = null
    private var companionActivity: CompanionActivity.Session? = null

    /** The companion over the game (no second screen, or Settings asks for it); null when it has a screen of its own. */
    private var companionOverlay: CompanionOverlay? = null
    private var resumed = false
    private var achievementPopups: AchievementPopups? = null
    private var achievementIndicators: AchievementIndicators? = null
    private var saveMirror: SaveMirror? = null
    private var singleScreen: SingleScreenPlayerHost? = null
    private var startupTasks: StartupTasks? = null
    private var singleScreenActions: SingleScreenQuickActions? = null
    private var perfOverlay: PerfOverlayView? = null
    private var touchController: TouchControllerView? = null

    /** SS: the DS's second screen, the corner view and the stylus (see DsScreens). */
    private var dsScreens: DsScreens? = null

    /**
     * Whether this is Android's top resumed activity: the one on the top focused display,
     * which is where controller key events go. Not the same as [hasWindowFocus], which is
     * per display: the game keeps window focus on its own screen even while key events
     * go to the other one.
     */
    private var topResumed = false

    /** This game's shader, from its `settings.json`; Off until the player picks one. */
    private var savedShader: ShaderChoice = ShaderChoice.OFF

    /** The write-permission question while it is up: one at a time, however often the pack's button is pressed. */
    private var consentDialog: AlertDialog? = null

    /** Works out the pack's permission button again (Settings may have changed while the player was away); null without a pack. */
    private var refreshWritePermission: (() -> Unit)? = null

    /**
     * The console this game is for as far as can be told before its ROM is read: what the library or a restart said,
     * else the file name. A DS game needs its second screen laid out from the start (see [startGame]).
     */
    private var plannedConsole: Console = Console.current

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        plannedConsole = intent.getStringExtra(EXTRA_CONSOLE)?.let(Console::byId)
            ?: intent.getStringExtra(EXTRA_ROM_FILE_NAME)?.let { RomHeader.platformForName(it)?.console }
            ?: Console.current
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_FULLSCREEN
            )
        if (BuildConfig.SINGLE_SCREEN) {
            window.setDecorFitsSystemWindows(false)
            val surface = GameView(this).apply { id = R.id.game_view; preserveEGLContextOnPause = true }
            val screens = if (plannedConsole == Console.NDS) DsScreens(this).also { it.main = surface; dsScreens = it } else null
            singleScreen = SingleScreenPlayerHost(this, surface,
                secondSurface = screens?.second, pipSurface = screens?.pip,
                onSwapMainScreen = { screens?.swapMain() },
                onKeys = { keys ->
                if (rewindScreen?.isShowing == true) rewindScreen?.onTouchKeys(keys)
                else if (::input.isInitialized) {
                    input.touchKeys = keys
                    if (input.peekKeys() and directionMask == 0) requestCompanionDraw()
                }
            }, onMenu = ::showQuickMenu,
                onQuickSave = { singleScreen?.releaseControls(); singleScreenActions?.save() },
                onQuickLoad = { singleScreen?.releaseControls(); singleScreenActions?.load() },
                onFastForward = { enabled -> if (::input.isInitialized) input.setTouchFastForward(enabled) },
                onSmoothing = { toggleSmoothing() },
            ).also { setContentView(it) }
            startupTasks = StartupTasks(post = { action -> companionHandler.post { action() } })
        } else setContentView(R.layout.activity_player)

        val romUriString = intent.getStringExtra(EXTRA_ROM_URI)
        val romFileName = intent.getStringExtra(EXTRA_ROM_FILE_NAME)
        if (romUriString == null || romFileName == null) {
            finish()
            return
        }

        val ready: (Result<GameSource>) -> Unit = { result ->
            result.onSuccess(::startGame).onFailure {
                Toast.makeText(this, getString(R.string.load_failed, romFileName), Toast.LENGTH_LONG).show()
                finish()
            }
        }
        if (BuildConfig.SINGLE_SCREEN) startupTasks?.submit({ readGameSource(romUriString, romFileName) }, ready)
        else ready(runCatching { readGameSource(romUriString, romFileName) })
    }

    /** The game to start: its ROM's bytes ([rom]), or for a DS or PS1 game where the core opens it ([disc]). */
    private data class GameSource(val rom: RomArchive.Rom?, val disc: GameDisc?, val header: RomHeader, val crc32: Long, val storage: GameStorage)

    /** DS: the ROM, linked or unpacked where the core can open it; closed once the core has let go of the game. */
    @Volatile private var romMount: RomMount? = null

    /** PS1: the disc's files, linked where the core can open them; closed once the core has let go of the game. */
    @Volatile private var discMount: DiscMount? = null

    private fun readGameSource(uri: String, fileName: String): GameSource = when (plannedConsole) {
        Console.PSP -> readPspGame(uri, fileName, com.khumam.gbaduo.psp.PspDisc.open(this, Uri.parse(uri), fileName))
        Console.NDS -> readDsGame(uri, fileName)
        // The name alone doesn't tell a PSP .iso, .chd or .pbp from a PS1 one; the library knows, other apps don't.
        Console.PSX -> (if (intent.hasExtra(EXTRA_CONSOLE)) null else com.khumam.gbaduo.psp.PspDisc.open(this, Uri.parse(uri), fileName))
            ?.let { readPspGame(uri, fileName, it) } ?: readPsxGame(uri, fileName)
        Console.N64 -> readN64Game(uri, fileName)
        else -> readRomGame(uri, fileName)
    }

    private fun readRomGame(uri: String, fileName: String): GameSource {
        val started = android.os.SystemClock.elapsedRealtime()
        val rom = contentResolver.openInputStream(Uri.parse(uri))?.use { stream ->
            // ZipInputStream otherwise makes 512-byte reads across a document provider.
            val input = if (BuildConfig.SINGLE_SCREEN) stream.buffered(64 * 1024) else stream
            RomArchive.readRom(fileName, input)
        }
            ?: error("No readable ROM")
        GameMarksStore.recordPlayed(this, fileName)   // feeds the home screen's Recent filter
        if (BuildConfig.SINGLE_SCREEN) android.util.Log.i("SSStartup", "ROM read: ${android.os.SystemClock.elapsedRealtime() - started} ms")
        val header = RomHeader.parse(rom.fileName, rom.bytes.copyOf(minOf(rom.bytes.size, RomHeader.SIZE)))
        val crc32 = RomIndex.crc32Of(rom.bytes)
        if (header.platform == Platform.NES) com.khumam.gbaduo.companion.CrcAliases.nesCoreCrc32(rom.bytes)?.let { com.khumam.gbaduo.companion.CrcAliases.put(crc32, it) }
        GameMarksStore.setLastTitle(this, GameTitle.display(fileName, header.title))   // the second screen's clock
        val storage = GameStorage.forGame(filesDir, header.platform, header.title, header.gameCode, crc32)
        LegacyMigration.migrate(filesDir, fileName, crc32, storage)
        storage.ensureDirs()
        if (BuildConfig.SINGLE_SCREEN) android.util.Log.i("SSStartup", "ROM preparation: ${android.os.SystemClock.elapsedRealtime() - started} ms")
        return GameSource(rom, null, header, crc32, storage)
    }

    /**
     * DS: lays the ROM out for the core (see RomMount) and works out who the game is: its header's title and
     * four-letter game code ("A2DE"), and the ROM's CRC32, which keep its saves, states and pack together.
     */
    private fun readDsGame(uri: String, fileName: String): GameSource {
        val started = android.os.SystemClock.elapsedRealtime()
        val mount = RomMount.open(this, Uri.parse(uri), fileName)
        romMount = mount
        GameMarksStore.recordPlayed(this, fileName)   // feeds the home screen's Recent filter
        val header = RomHeader.parse(mount.romName, mount.head(RomHeader.SIZE))
        val crc32 = mount.crc32()
        android.util.Log.i("DSStartup", "rom ${mount.path}: code '${header.gameCode}', ${android.os.SystemClock.elapsedRealtime() - started} ms")
        GameMarksStore.setLastTitle(this, GameTitle.display(fileName, header.title))   // the second screen's clock
        val storage = GameStorage.forGame(filesDir, header.platform, header.title, header.gameCode, crc32)
        storage.ensureDirs()
        val disc = GameDisc(mount.path, DsBios.linkInto(this, mount.dir).absolutePath, header.gameCode, crc32)
        return GameSource(null, disc, header, crc32, storage)
    }

    /**
     * N64: the cartridge, laid out where the core can read it (see RomMount, as for the DS), and who the game is: its
     * header's internal name and game id ("CZLE"), and the ROM's CRC32. The core keeps its own files (its game
     * database, GLideN64's shader cache) in one folder for every game.
     */
    private fun readN64Game(uri: String, fileName: String): GameSource {
        val started = android.os.SystemClock.elapsedRealtime()
        val mount = RomMount.open(this, Uri.parse(uri), fileName)
        romMount = mount
        GameMarksStore.recordPlayed(this, fileName)   // feeds the home screen's Recent filter
        val header = RomHeader.parse(mount.romName, mount.head(RomHeader.SIZE))
        val crc32 = mount.crc32()
        android.util.Log.i("N64Startup", "rom ${mount.path}: code '${header.gameCode}', ${android.os.SystemClock.elapsedRealtime() - started} ms")
        GameMarksStore.setLastTitle(this, GameTitle.display(fileName, header.title))   // the second screen's clock
        val storage = GameStorage.forGame(filesDir, header.platform, header.title, header.gameCode, crc32)
        storage.ensureDirs()
        val system = com.khumam.gbaduo.n64.N64Textures.systemDir(this).apply { mkdirs() }
        com.khumam.gbaduo.n64.N64Textures.setLastGame(this, com.khumam.gbaduo.n64.N64Textures.internalName(mount.head(0x40)))
        val disc = GameDisc(mount.path, system.absolutePath, header.gameCode, crc32)
        return GameSource(null, disc, header, crc32, storage)
    }

    /**
     * PS1: lays the game's files out for the core (see DiscMount) and works out who the game is: its disc's serial
     * ("SLUS-00892"), or its title without a serial, which keeps its memory card and states together.
     */
    private fun readPsxGame(uri: String, fileName: String): GameSource {
        val started = android.os.SystemClock.elapsedRealtime()
        val mount = DiscMount.open(this, Uri.parse(uri), fileName)
        discMount = mount
        GameMarksStore.recordPlayed(this, fileName)   // feeds the home screen's Recent filter
        val serial = NativeDisc.serial(mount.firstDisc).orEmpty()
        val title = mount.listed.title
        val crc32 = DiscFiles.identityCrc32(serial, title)
        android.util.Log.i("PS1Startup", "disc ${mount.path}: serial '$serial', ${android.os.SystemClock.elapsedRealtime() - started} ms")
        val header = RomHeader(Platform.PSX, title, serial)
        GameMarksStore.setLastTitle(this, GameTitle.display(fileName, header.title))   // the second screen's clock
        PsxTextures.setLastGame(this, serial)
        var storage = GameStorage.forGame(filesDir, header.platform, header.title, header.gameCode, crc32)
        if (PsxTextures.packFor(this, serial) != null && PsxEmulator.chosen(storage.settings) == null) {
            // A game with a texture pack needs SwanStation; read again, for SwanStation's save states.
            PsxEmulator.choose(storage.settings, PsxEmulator.SWANSTATION)
            storage = GameStorage.forGame(filesDir, header.platform, header.title, header.gameCode, crc32)
            runOnUiThread { Toast.makeText(this, "This game has a texture pack, so it now runs on SwanStation. Its memory card is the same; " +
                "older save states need PCSX ReARMed (quick menu > PS1 performance).", Toast.LENGTH_LONG).show() }
        }
        storage.ensureDirs()
        val disc = GameDisc(mount.path, Bios.linkInto(this, mount.dir).absolutePath, serial, crc32)
        return GameSource(null, disc, header, crc32, storage)
    }

    /**
     * PSP: the game's file, laid out where the core can read it as it plays (see DiscMount), and who the game is: its
     * id ("ULUS-10041", see PspDisc), or its file's name for homebrew. Its saves go to a memory stick of its own.
     */
    private fun readPspGame(uri: String, fileName: String, info: com.khumam.gbaduo.psp.PspDisc.Info?): GameSource {
        val started = android.os.SystemClock.elapsedRealtime()
        val mount = DiscMount.open(this, Uri.parse(uri), fileName)
        discMount = mount
        GameMarksStore.recordPlayed(this, fileName)   // feeds the home screen's Recent filter
        val serial = info?.serial.orEmpty()
        val title = DiscFiles.stem(fileName)
        val crc32 = com.khumam.gbaduo.psp.PspDisc.identityCrc32(serial, fileName)
        val header = RomHeader(Platform.PSP, title, serial)
        GameMarksStore.setLastTitle(this, GameTitle.display(fileName, header.title))   // the second screen's clock
        val storage = GameStorage.forGame(filesDir, header.platform, header.title, header.gameCode, crc32)
        storage.ensureDirs()
        val system = com.khumam.gbaduo.psp.PspSystem.dir(this)
        // This file, not the playlist a set of discs gets.
        val path = File(mount.dir, fileName).takeIf { it.exists() }?.path ?: mount.firstDisc
        android.util.Log.i("PSPStartup", "game $path: id '$serial', ${android.os.SystemClock.elapsedRealtime() - started} ms")
        val disc = GameDisc(path, system.path, serial, crc32, com.khumam.gbaduo.psp.PspSaves(storage.dir))
        return GameSource(null, disc, header, crc32, storage)
    }

    /**
     * The save folder's newer saves, before the core opens the game's own. PSP: whatever the last session left unpacked
     * goes into the save file first, and a newer save file goes onto the memory stick after.
     */
    private fun takeInSaves(mirror: SaveMirror?, source: GameSource) {
        // After a transfer that is still replacing them; and for one that was cut off half-way, the saves from before it.
        synchronized(com.khumam.gbaduo.transfer.PlayingGame) {
            com.khumam.gbaduo.transfer.SaveFiles(source.storage.dir, com.khumam.gbaduo.transfer.PhoneLayout(source.header.platform == Platform.PSX)).recover()
        }
        val psp = source.disc?.pspSaves
        runCatching { psp?.pack() }.onFailure { android.util.Log.w("PSPStartup", "saves not packed", it) }
        mirror?.syncIn()
        val unpacked = runCatching { psp?.unpack() ?: true }
            .onFailure { android.util.Log.w("PSPStartup", "saves not unpacked", it) }.getOrDefault(false)
        if (!unpacked) runOnUiThread {
            if (!isFinishing) Toast.makeText(this, "This game's save file isn't a zip of PSP saves, so it was left alone.", Toast.LENGTH_LONG).show()
        }
    }

    private fun startGame(source: GameSource) {
        if (isFinishing || isDestroyed) return
        // Each console has its own native library and a process can load only one: another console's game needs a
        // fresh process, which picks this game up again.
        // A DS game also needs its second screen laid out and its ROM opened its own way, both decided before the ROM
        // was read: when that guess was wrong (an archive), start again knowing the console.
        val console = source.header.platform.console
        val isDs = console == Console.NDS
        val opensFile = isDs || console == Console.PSX || console == Console.N64 || console == Console.PSP
        val setUpWrong = opensFile != (source.disc != null) || (BuildConfig.SINGLE_SCREEN && isDs != (dsScreens != null))
        if (!NativeLibs.canRun(console) || setUpWrong) {
            romMount?.close()
            discMount?.close()
            ProcessRestart.relaunch(this, Intent(intent).putExtra(EXTRA_CONSOLE, console.id))
            return
        }
        Console.current = console
        Console.remember(this, console)
        val mirror = SaveMirror.forGame(this, source.storage,
            intent.getStringExtra(EXTRA_ROM_FILE_NAME) ?: source.header.title)?.also {
            it.onUnavailable = {
                runOnUiThread {
                    if (!isFinishing) Toast.makeText(this, R.string.save_folder_unavailable, Toast.LENGTH_LONG).show()
                }
            }
        }
        if (BuildConfig.SINGLE_SCREEN) {
            startupTasks?.submit({ takeInSaves(mirror, source) }) {
                saveMirror = mirror
                startEmulation(source)
            }
        } else {
            takeInSaves(mirror, source)
            saveMirror = mirror
            startEmulation(source)
        }
    }

    private fun startEmulation(source: GameSource) {
        val (rom, disc, header, crc32, storage) = source

        // With a save folder set, take in newer saves from it (another device) before the
        // core opens game.sav, then mirror changes out while playing.
        input = InputMapper(ControlPrefs.load(this, Console.current).forConsole(Console.current))
        audioOut = AudioOut()
        val gameView = findViewById<GameView>(R.id.game_view)
        savedShader = ShaderSettings.forGame(this, storage.settings)
        gameView.setShader(savedShader)
        gameView.onShaderError = { message -> Toast.makeText(this, getString(R.string.shader_start_failed, message), Toast.LENGTH_LONG).show() }
        gameView.setColorCorrection(ColorSettings.forGame(this, storage.settings))
        gameView.setIntegerScaling(ScaleSettings.integer(this))
        gameView.setAspectRatio(AspectSettings.default(this))
        gameView.setTiltShift(TiltShiftSettings.default(this))
        com.khumam.gbaduo.emu.SmoothingSettings.game = crc32
        com.khumam.gbaduo.emu.SmoothingSettings.apply(this, smoothingViews(gameView))
        singleScreen?.setSmoothingShown(com.khumam.gbaduo.emu.SmoothingSettings.enabled(this, Console.current))
        dsScreens?.extras?.forEach { view ->
            view.setShader(savedShader)
            view.setColorCorrection(ColorSettings.forGame(this, storage.settings))
            view.setIntegerScaling(ScaleSettings.integer(this))
            view.setAspectRatio(AspectSettings.default(this))
        }
        RetroAchievements.init(this)
        achievementPopups = AchievementPopups(
            findViewById(android.R.id.content) as android.widget.FrameLayout,
            gameArea = { singleScreen?.gameScreenBounds() },
            playtime = ::currentGamePlaytime,
        )
            .also { it.attach() }
        achievementIndicators = AchievementIndicators(findViewById(android.R.id.content) as android.widget.FrameLayout) { singleScreen?.gameScreenBounds() }
            .also { it.attach() }
        if (header.platform.console == Console.GBA) {
            singleScreen?.setGameSize(if (header.platform == Platform.GBA) 240 else 160,
                if (header.platform == Platform.GBA) 160 else 144)
        } else {
            singleScreen?.setGameSize(Console.current.frameWidth, Console.current.frameHeight)
            // Laid out the way a TV showed it (4:3), not as square pixels (8:7), like RetroArch.
            Console.current.displayAspect?.let { singleScreen?.setGameAspect(it) }
        }
        val ambientOn = storage.settings.getString(GameSettingsKeys.AMBIENT) == GameSettingsKeys.AMBIENT_ON
        gameView.setAmbient(ambientOn)
        // DS: the picture and performance settings, before the core first reads its options.
        when (Console.current) {
            Console.NDS -> { NativeLibs.load(Console.NDS); DsSettings.apply(this) }
            // PS1: the performance settings and BIOS choice, before the core first reads its options.
            Console.PSX -> { NativeLibs.load(Console.PSX); PsxSettings.start(this, storage.settings, header.gameCode) }
            // N64: the picture and performance settings, before the core first reads its options.
            // If the last N64 start closed the app before the game got going, this one starts with safe settings.
            Console.N64 -> {
                NativeLibs.load(Console.N64)
                if (com.khumam.gbaduo.n64.N64Settings.beginStart(this)) {
                    Toast.makeText(this, "N64 closed last time, so this start uses safe settings (GLideN64, no auto-load)",
                        Toast.LENGTH_LONG).show()
                }
                val cheatsOn = if (hardcore) emptyList() else com.khumam.gbaduo.cheats.CheatStore.forGameDir(storage.dir).load().active()
                com.khumam.gbaduo.n64.N64Settings.sixtyFpsGame = com.khumam.gbaduo.n64.SixtyFps.expected(this, crc32, cheatsOn, cheats = !hardcore)
                com.khumam.gbaduo.n64.N64Settings.apply(this)
                window.decorView.postDelayed({ com.khumam.gbaduo.n64.N64Settings.started(this) }, N64_STARTED_MS)
                showN64TextureNote()
            }
            // PSP: the picture and performance settings, before the core first reads its options.
            Console.PSP -> { NativeLibs.load(Console.PSP); com.khumam.gbaduo.psp.PspSettings.apply(this) }
            else -> Unit
        }
        emu = EmuThread(rom?.bytes, disc, storage.saveFile.absolutePath, gameView, audioOut, input, dsScreens?.second)
        dsScreens?.let { screens ->
            screens.emu = emu
            screens.settings = storage.settings
            emu.mainScreen = DsScreens.mainScreenFor(storage.settings, header.gameCode)
            emu.pipView = screens.pip
            screens.attachStylus()
        }
        StudioConnectionSettings.applyTo(this, emu)
        emu.hardcore = hardcore
        if (Console.current == Console.N64) {
            val app = applicationContext
            emu.sixtyFps = com.khumam.gbaduo.n64.SixtyFpsSession(com.khumam.gbaduo.n64.SixtyFps.saved(app, crc32),
                save = { com.khumam.gbaduo.n64.SixtyFps.save(app, crc32, it) })
                .also {
                    if (!hardcore) it.ocarina = com.khumam.gbaduo.n64.SixtyFps.ocarina(app)
                    it.fastProcessor = com.khumam.gbaduo.n64.N64Settings.fastProcessor(this)
                }
            sixtyFpsCrc = crc32
            sixtyFpsCheats = com.khumam.gbaduo.cheats.CheatStore.forGameDir(storage.dir)
        }
        // A PSP state is the whole console, too big and slow to take while playing.
        emu.rewind = if (Console.current == Console.PSP) null else com.khumam.gbaduo.emu.RewindSettings.load(this)
        emu.ffMultiplier = FastForwardSpeed.get(this)
        emu.gameSpeed = GameSpeed.get(this) / 100.0
        if (!hardcore) {
            // The cheats left on last time are on again from the first frame.
            val activeCheats = com.khumam.gbaduo.cheats.CheatStore.forGameDir(storage.dir).load().active()
            if (activeCheats.isNotEmpty()) emu.cheats.request(activeCheats)
        }
        SaveStates(storage).clearUndo()
        if (AutoState.save(this)) emu.autoSavePath = storage.autoState.absolutePath
        val safeN64 = Console.current == Console.N64 && com.khumam.gbaduo.n64.N64Settings.safeStart
        if (AutoState.load(this) && !safeN64) emu.autoLoadPath = storage.autoState.absolutePath
        emu.wideMode = when (storage.settings.getString(GameSettingsKeys.WIDE)) {
            GameSettingsKeys.WIDE_ON -> WideMode.WIDE
            GameSettingsKeys.WIDE_EXTRA -> WideMode.EXTRA
            else -> WideMode.OFF
        }
        emu.ambientOn = ambientOn
        syncSingleScreenDisplayOptions()
        if (singleScreen != null) singleScreenActions = SingleScreenQuickActions(
            ready = { emu.loaded }, submit = { path, save, done -> emu.requestState(path, save, done) },
            path = SaveStates(storage).slotPath(0)
        ) { message ->
            if (!isFinishing && !isDestroyed) Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
        if (BuildConfig.SINGLE_SCREEN) emu.paused = !resumed
        saveMirror?.let { mirror ->
            emu.onSaveDataChanged = mirror::requestOut
        }
        // SS also releases audio here: destruction must not release a track while a slow
        // native startup is still using it. Both resources belong to this one session.
        emu.onStopped = {
            romMount?.close() // the core has let go of the ROM
            discMount?.close()
            saveMirror?.finish()
            if (BuildConfig.SINGLE_SCREEN) audioOut.release()
        }
        emu.start()
        playing = Playing(emu, header.platform.id, crc32).also { com.khumam.gbaduo.transfer.PlayingGame.now = it }
        perfOverlay = PerfOverlayView(findViewById(android.R.id.content) as android.widget.FrameLayout, PerfOverlaySettings.default(this)) { emu.framesRun }
            .also { it.attach() }
        // SS draws its own touch controls around the picture.
        if (singleScreen == null && TouchControlsSettings.enabled(this)) addTouchController(gameView)

        // The quick menu and companion screen talk to the core, so wait until the emu thread has loaded it.
        waitForLoadThenSetUp(gameView, header, crc32, storage)
    }

    override fun onNewIntent(incoming: Intent) {
        super.onNewIntent(incoming)
        if (incoming.getStringExtra(EXTRA_ROM_URI) == null) return
        val sameRom = incoming.getStringExtra(EXTRA_ROM_URI) == intent.getStringExtra(EXTRA_ROM_URI)
        setIntent(incoming)
        // Debug singleTask keeps one native core owner. Recreate destroys the old
        // emulation session before onCreate starts another ROM.
        if (!sameRom) recreate()
    }

    /** This game, for a transfer of its saves (see TransferActivity, which is then in front). */
    private inner class Playing(private val emu: EmuThread, override val platform: String, override val crc32: Long) : com.khumam.gbaduo.transfer.PlayingGame {
        override fun writeSaves() {
            if (!emu.writeSaves(20)) throw com.khumam.gbaduo.transfer.TransferProblem("The open game didn't write its save. Close it and try again.")
        }

        override fun closeFor(action: () -> Unit) {
            startAgain = true
            try {
                synchronized(com.khumam.gbaduo.transfer.PlayingGame) {
                    emu.shutdownUnsaved()
                    emu.join(20_000)
                    if (emu.isAlive) throw com.khumam.gbaduo.transfer.TransferProblem("The open game couldn't be closed, so nothing was replaced. Close it and try again.")
                    action()
                }
            } finally {
                runOnUiThread { if (resumed && startAgain && !isDestroyed) { startAgain = false; recreate() } }
            }
        }
    }

    private var playing: Playing? = null

    /** A transfer closed the game to replace its saves: it starts again with them once this is in front. */
    @Volatile private var startAgain = false

    /** Settings > Controller > Touch controller: the on-screen GBA buttons, just above the game picture. */
    private fun addTouchController(gameView: GameView) {
        val root = gameView.parent as ViewGroup
        val view = TouchControllerView(this, onKeys = { if (rewindScreen?.isShowing == true) rewindScreen?.onTouchKeys(it) else input.touchKeys = it }, onMenu = ::openQuickMenu)
        root.addView(view, root.indexOfChild(gameView) + 1, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        touchController = view
    }

    /** Wide view off, wide or extra wide for this game (from the companion screen's button), kept in the game's settings. */
    private fun setWide(mode: WideMode, storage: GameStorage) {
        if (mode != WideMode.OFF && !emu.wideAvailable) {
            Toast.makeText(this, R.string.wide_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        storage.settings.put(
            GameSettingsKeys.WIDE,
            when (mode) {
                WideMode.OFF -> null
                WideMode.WIDE -> GameSettingsKeys.WIDE_ON
                WideMode.EXTRA -> GameSettingsKeys.WIDE_EXTRA
            },
        )
        emu.wideMode = mode
        syncSingleScreenDisplayOptions()
        emu.requestSnapshot()
    }

    /** Ambient on or off for this game (from the companion screen's button), kept in the game's settings. */
    private fun setAmbient(on: Boolean, storage: GameStorage) {
        storage.settings.put(GameSettingsKeys.AMBIENT, if (on) GameSettingsKeys.AMBIENT_ON else null)
        emu.ambientOn = on
        findViewById<GameView>(R.id.game_view).setAmbient(on)
        emu.requestSnapshot()
    }

    private fun syncSingleScreenDisplayOptions() {
        singleScreen?.setDisplayOptions(AspectSettings.default(this), ScaleSettings.integer(this),
            wide = emu.wideMode != WideMode.OFF && emu.wideAvailable)
    }

    private fun waitForLoadThenSetUp(gameView: GameView, header: RomHeader, crc32: Long, storage: GameStorage) {
        gameView.post(object : Runnable {
            override fun run() {
                if (!emu.isAlive) {
                    if (singleScreen != null && !isFinishing && !isDestroyed) {
                        Toast.makeText(this@PlayerActivity, getString(R.string.load_failed, header.title), Toast.LENGTH_LONG).show()
                        finish()
                    }
                    return
                }
                if (emu.loaded) {
                    if (Console.current == Console.PSX && NativeCore.psxOnSwanStation() && !NativeCore.psxOnGpu()) {
                        Toast.makeText(this@PlayerActivity, "SwanStation couldn't use Vulkan on this device, so HD textures and the higher resolution are off.",
                            Toast.LENGTH_LONG).show()
                    }
                    quickMenu = QuickMenu(
                        context = this@PlayerActivity,
                        emu = emu,
                        states = SaveStates(storage),
                        initialShader = savedShader,
                        initialTilt = TiltShiftSettings.default(this@PlayerActivity),
                        initialIntegerScaling = ScaleSettings.integer(this@PlayerActivity),
                        hardcore = hardcore,
                        onSetFfSpeed = { emu.ffMultiplier = it; FastForwardSpeed.set(this@PlayerActivity, it) },
                        onSetGameSpeed = { emu.gameSpeed = it / 100.0; GameSpeed.set(this@PlayerActivity, it) },
                        onSetShader = { savedShader = it; storage.settings.put(GameSettingsKeys.SHADER, it.id); gameView.setShader(it); dsScreens?.extras?.forEach { v -> v.setShader(it) } },
                        onSetTiltShift = { TiltShiftSettings.setDefault(this@PlayerActivity, it); gameView.setTiltShift(it) },
                        onSetIntegerScaling = {
                            ScaleSettings.setInteger(this@PlayerActivity, it)
                            gameView.setIntegerScaling(it)
                            dsScreens?.extras?.forEach { v -> v.setIntegerScaling(it) }
                            syncSingleScreenDisplayOptions()
                        },
                        onQuit = { finish() },
                        onAchievements = { done -> RetroAchievements.show(this@PlayerActivity, done) },
                        onCheats = if (hardcore) null else fun(done: () -> Unit) {
                            com.khumam.gbaduo.cheats.CheatsDialog(
                                this@PlayerActivity, com.khumam.gbaduo.cheats.CheatStore.forGameDir(storage.dir), emu.cheats,
                                pickFile = ::pickCheatFile, onDone = done,
                                retroArch = retroArchCheats(header.platform),
                                gameNames = listOf(intent.getStringExtra(EXTRA_ROM_FILE_NAME).orEmpty(), header.title),
                            ).show()
                        },
                        screenToggles = singleScreen?.let { host ->
                            listOf<Pair<() -> String, () -> Unit>>(
                                Pair({ if (host.touchControlsHidden) "Touch controls: Hidden" else "Touch controls: Shown" },
                                    { host.setTouchControlsHidden(!host.touchControlsHidden) }),
                                Pair({ if (host.cornerButtonsHidden) "Menu & Swap buttons: Hidden (Back opens the menu)" else "Menu & Swap buttons: Shown" },
                                    { host.setCornerButtonsHidden(!host.cornerButtonsHidden) }),
                                Pair({ if (host.borderlessScreen) "Borderless screen: On" else "Borderless screen: Off" },
                                    { host.setBorderlessScreen(!host.borderlessScreen) }),
                                Pair({ if (host.landscapeGameOnly) "Game only in landscape: On" else "Game only in landscape: Off" },
                                    { host.setLandscapeGameOnly(!host.landscapeGameOnly) }),
                            ) + if (dsScreens == null) emptyList<Pair<() -> String, () -> Unit>>() else listOf<Pair<() -> String, () -> Unit>>(
                                Pair({ if (host.joinedScreens) "Screens together (no gap): On" else "Screens together (no gap): Off" },
                                    { host.setJoinedScreens(!host.joinedScreens) }),
                                Pair({ getString(R.string.ds_pip, if (host.pictureInPicture) "On" else "Off") },
                                    { host.setPictureInPicture(!host.pictureInPicture) }),
                            )
                        } ?: emptyList(),
                        onPerformance = when (Console.current) {
                            Console.NDS -> fun(done: () -> Unit) { DsSettings.showMenu(this@PlayerActivity, done) }
                            Console.PSX -> fun(done: () -> Unit) { PsxSettings.showMenu(this@PlayerActivity, done) }
                            Console.N64 -> fun(done: () -> Unit) { com.khumam.gbaduo.n64.N64Settings.showMenu(this@PlayerActivity, done) }
                            Console.PSP -> fun(done: () -> Unit) { com.khumam.gbaduo.psp.PspSettings.showMenu(this@PlayerActivity, done) }
                            else -> null
                        },
                        screenLayout = singleScreen?.let { host ->
                            dsScreens?.let { screens ->
                                Pair({ "Screen layout: " + (DsLayout.current(host, emu.mainScreen)?.label ?: host.screenModeLabel) },
                                    { done: () -> Unit -> DsLayout.showMenu(this@PlayerActivity, host, screens, done) })
                            }
                        },
                        smoothing = Pair({ smoothingLabel() }, { done: () -> Unit -> showSmoothingMenu(done) }),
                        sixtyFps = if (Console.current != Console.N64) null
                            else Pair({ sixtyFpsLabel() }, { done: () -> Unit -> toggleSixtyFps(done) }),
                        onTransfer = {
                            startActivity(com.khumam.gbaduo.transfer.TransferActivity.intent(this@PlayerActivity,
                                com.khumam.gbaduo.transfer.TransferGame(header.platform.id, crc32, header.title, header.gameCode)))
                        },
                    )
                    singleScreen?.gameLoaded()
                    val notes = PlayerNotes(findViewById(android.R.id.content) as android.widget.FrameLayout).also { playerNotes = it }
                    if (emu.rewind?.let { it.enabled && it.screen } == true && !hardcore) rewindScreen = RewindScreen(
                        activity = this@PlayerActivity, emu = emu, gameView = gameView,
                        mayResume = { resumed && quickMenu?.isShowing != true && companionOverlay?.isShowing != true && consentDialog?.isShowing != true },
                        note = { notes.show(getString(it)) }, gameButton = input::gameButton,
                    )
                    hotkeys = HotkeyActions(
                        activity = this@PlayerActivity, emu = emu, states = SaveStates(storage), storage = storage, hardcore = hardcore,
                        rewindOn = emu.rewind?.enabled == true, rewindScreen = rewindScreen,
                        quickMenu = quickMenu!!, notes = notes, onQuit = { finish() },
                    )
                    setUpCompanion(header, crc32, storage)
                } else {
                    gameView.postDelayed(this, 16)
                }
            }
        })
    }

    /**
     * Shows the companion on the screen the game isn't on: a Presentation on the
     * second screen when the game is on the main one, or [CompanionActivity] on the
     * main screen when the game was opened on the second one.
     */
    private fun setUpCompanion(header: RomHeader, crc32: Long, storage: GameStorage) {
        val controller = CompanionController(this, header.title, header.gameCode, crc32)
        if (singleScreen != null) {
            companionScreen = controller
            startupTasks?.submit({
                val packsDir = File(filesDir, "packs")
                val manifest = storage.packId?.let { PackStore(packsDir).byId(it) }
                manifest?.let { pack ->
                    val directory = File(packsDir, pack.id)
                    Triple(pack, directory, runCatching { PreparedCompanion.load(this, pack, directory) })
                }
            }) { result ->
                singleScreen?.showCompanion(controller)
                result.onSuccess { assignment ->
                    if (assignment != null) {
                        val (manifest, directory, prepared) = assignment
                        prepared.onSuccess { sources ->
                            if (controller.showPreparedPack(manifest, directory, sources)) {
                                singleScreen?.setCompanionPackActive(true)
                                bindCompanion(controller, manifest, directory, header, storage)
                            }
                        }.onFailure { controller.showLoadError(manifest, it) }
                    }
                }.onFailure { android.util.Log.e("SingleScreen", "Could not resolve assigned companion", it) }
            }
            return
        }
        val displayManager = getSystemService(DisplayManager::class.java)
        val gameDisplay = display?.displayId ?: CompanionPlacement.MAIN_DISPLAY
        val presentationDisplays = displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).map { it.displayId }
        val placement = CompanionPlacement.choose(gameDisplay, presentationDisplays)
        // With a second screen, the player may want it left alone or just dark; one screen keeps the on-demand overlay.
        if (placement !is CompanionPlacement.Target.Overlay) {
            when (CompanionSettings.mode(this)) {
                CompanionMode.OFF -> return
                CompanionMode.BLANK_ART -> {
                    showBlankCompanion(placement, displayManager, header, crc32)
                    return
                }
                CompanionMode.ACTIVE -> Unit
            }
        }
        when (val target = placement) {
            is CompanionPlacement.Target.Presentation -> {
                val display = displayManager.getDisplay(target.displayId) ?: return
                val presentation = CompanionPresentation(this, display, controller, onKey = ::handleKeyEvent)
                try {
                    presentation.show()
                } catch (e: WindowManager.InvalidDisplayException) {
                    // The second screen was listed but went away (or off) before the window opened: over the game instead.
                    Log.w("PlayerActivity", "Companion screen unavailable, showing it over the game", e)
                    showOverlayTarget(controller)
                }
                if (companionOverlay == null) companionPresentation = presentation
            }
            is CompanionPlacement.Target.Activity -> {
                companionActivity = CompanionActivity.show(this, target.displayId, controller, onKey = ::handleKeyEvent, onBecameTop = ::keepFocusOnGame)
                    ?: return
            }
            CompanionPlacement.Target.Overlay -> showOverlayTarget(controller)
        }
        companionScreen = controller
        // Typing in a pack's text field makes the companion's window focusable; when it ends the game takes the controller back.
        if (companionOverlay == null) controller.onTextEntryEnded = ::returnFocusToGame

        val packsDir = File(filesDir, "packs")
        val manifest = storage.packId?.let { PackStore(packsDir).byId(it) } ?: return
        val packDir = File(packsDir, manifest.id)
        if (!controller.showPack(manifest, packDir)) return

        bindCompanion(controller, manifest, packDir, header, storage)
    }

    private fun bindCompanion(controller: CompanionController, manifest: PackManifest, packDir: File, header: RomHeader, storage: GameStorage) {
        emu.activePackDir = packDir
        // What the pack's code is now: a write permission given to other code doesn't count.
        val fingerprint = if (manifest.canWriteMemory) PackFingerprint.of(packDir) else ""
        emu.writeAccess = writeAccessFor(manifest, storage, fingerprint)
        emu.writePermission = writePermissionFor(manifest, storage, fingerprint)
        refreshWritePermission = {
            val now = writePermissionFor(manifest, storage, fingerprint)
            // Not while the question is up: its answer sets both.
            if (now != emu.writePermission && consentDialog?.isShowing != true) {
                emu.writeAccess = writeAccessFor(manifest, storage, fingerprint)   // what the button shows is what holds
                emu.writePermission = now
                emu.requestSnapshot()
            }
        }
        // Named as the library shows it ("The Legend of Zelda: The Minish Cap"), not by its header code.
        val gameName = GameTitle.display(intent.getStringExtra(EXTRA_ROM_FILE_NAME).orEmpty(), header.title)
        emu.onWriteConsentNeeded = { runOnUiThread { askWriteConsent(manifest, gameName, storage, fingerprint) } }
        emu.activePack = manifest
        emu.onSnapshot = { snapshot -> latestCompanionSnapshot.offer(snapshot); requestCompanionDraw() }
        // Taps on the companion screen reach the pack's Lua through the emu thread.
        emu.onActionResult = { result -> runOnUiThread { companionScreen?.applyScriptResult(result) } }
        controller.onUiChange = emu::setUiState
        controller.onScriptCall = { name, args ->
            when {
                WideControl.handles(name) -> setWide(WideControl.next(emu.wideMode, args), storage)
                AmbientControl.handles(name) -> setAmbient(AmbientControl.next(emu.ambientOn, args), storage)
                WritePermissionControl.handles(name) -> reaskWriteConsent(manifest, gameName, storage, fingerprint)
                else -> emu.callAction(name, args)
            }
        }
        emu.setUiState(controller.uiState)
    }

    /**
     * May [manifest]'s actions change this game? Only when the pack asks for it, the
     * "Allow packs to write to the game" setting is on, and the player allowed this pack
     * for this game; [EmuThread.WriteAccess.ASK] when they haven't been asked yet.
     */
    private fun writeAccessFor(manifest: PackManifest, storage: GameStorage, fingerprint: String): EmuThread.WriteAccess = when {
        hardcore || !manifest.canWriteMemory || !CompanionSettings.allowWrites(this) -> EmuThread.WriteAccess.NONE
        else -> when (storage.writeConsent(manifest.id, fingerprint)) {
            true -> EmuThread.WriteAccess.ALLOWED
            false -> EmuThread.WriteAccess.NONE
            null -> EmuThread.WriteAccess.ASK
        }
    }

    /** What the pack's permission button shows: the stored answer, unless Settings or hardcore keep packs from changing games. */
    private fun writePermissionFor(manifest: PackManifest, storage: GameStorage, fingerprint: String): WritePermission = when {
        !manifest.canWriteMemory -> WritePermission.NONE
        hardcore || !CompanionSettings.allowWrites(this) -> WritePermission.OFF
        else -> when (storage.writeConsent(manifest.id, fingerprint)) {
            true -> WritePermission.ALLOWED
            false -> WritePermission.DENIED
            null -> WritePermission.ASK
        }
    }

    /**
     * The permission button: the player is asked again now, whatever they answered before. A Yes gets a safety save
     * state only when there is none yet: the one there was made before the pack's first change, and a new one would
     * already hold the pack's changes. Nothing to ask when the pack can't change games here at all.
     */
    private fun reaskWriteConsent(manifest: PackManifest, gameTitle: String, storage: GameStorage, fingerprint: String) {
        runOnUiThread {
            when (writePermissionFor(manifest, storage, fingerprint)) {
                WritePermission.NONE -> Unit
                WritePermission.OFF -> Toast.makeText(
                    this, if (hardcore) R.string.pack_permission_hardcore else R.string.pack_permission_off, Toast.LENGTH_LONG,
                ).show()
                else -> askWriteConsent(manifest, gameTitle, storage, fingerprint, reask = true)
            }
        }
    }

    /** The first time a pack is about to change a game: asks, pausing the game meanwhile. Saved per pack and game, for this version of the pack. */
    private fun askWriteConsent(manifest: PackManifest, gameTitle: String, storage: GameStorage, fingerprint: String, reask: Boolean = false) {
        if (isFinishing || isDestroyed || consentDialog?.isShowing == true) return
        val wasPaused = emu.paused
        emu.paused = true
        fun answer(allowed: Boolean) {
            storage.setWriteConsent(manifest.id, allowed, fingerprint)
            emu.writePermission = if (allowed) WritePermission.ALLOWED else WritePermission.DENIED
            emu.requestSnapshot()
            emu.answerWriteConsent(
                if (allowed) EmuThread.WriteAccess.ALLOWED else EmuThread.WriteAccess.NONE,
                // A save state to go back to, made just before the pack's first change (kept when re-asked).
                safetyState = storage.beforePackWriteState.takeIf { allowed && !(reask && it.exists()) }?.absolutePath,
            )
            emu.paused = wasPaused || !resumed
        }
        consentDialog = AlertDialog.Builder(this)
            .setTitle(R.string.pack_write_title)
            .setMessage(getString(R.string.pack_write_message, manifest.name, gameTitle))
            .setPositiveButton(R.string.pack_write_allow) { _, _ -> answer(true) }
            .setNegativeButton(R.string.pack_write_deny) { _, _ -> answer(false) }
            .setOnDismissListener { consentDialog = null }
            .setCancelable(false)
            .show()
    }

    /** [CompanionMode.BLANK_ART]: a black second screen with the faded cartridge, no pack and no touch. */
    private fun showBlankCompanion(target: CompanionPlacement.Target, displayManager: DisplayManager, header: RomHeader, crc32: Long) {
        val blank: (Context) -> View = { ctx -> CompanionBlankView(ctx, GameTitle.display(intent.getStringExtra(EXTRA_ROM_FILE_NAME).orEmpty(), header.title), header.gameCode, header.platform, crc32) }
        when (target) {
            is CompanionPlacement.Target.Presentation -> {
                val display = displayManager.getDisplay(target.displayId) ?: return
                val presentation = CompanionPresentation(this, display, null, onKey = ::handleKeyEvent, blank = blank)
                try {
                    presentation.show()
                    companionPresentation = presentation
                } catch (e: WindowManager.InvalidDisplayException) {
                    Log.w("PlayerActivity", "Second screen unavailable, leaving it blank", e)
                }
            }
            is CompanionPlacement.Target.Activity ->
                companionActivity = CompanionActivity.show(this, target.displayId, null, onKey = ::handleKeyEvent, onBecameTop = ::keepFocusOnGame, blank = blank)
            CompanionPlacement.Target.Overlay -> Unit
        }
    }

    /**
     * Keeps the controller on the game. Android sends controller input to the focused
     * window, and focus can follow the "top" activity to the other screen: that happens
     * when [CompanionActivity] opens on the main screen, or is raised there again. The
     * companion's windows can't take focus themselves (and a [CompanionPresentation] is no
     * activity at all), so this is the one case to handle: each time, if the game is no
     * longer the top resumed activity a moment later, it moves itself back to the front
     * and takes the controller back.
     * Not while the quick menu is open (it has focus then) or the game is in the background.
     */
    private fun keepFocusOnGame() {
        val decor = window.decorView
        decor.removeCallbacks(reclaimFocus)
        decor.postDelayed(reclaimFocus, FOCUS_CHECK_DELAY_MS)
    }

    /**
     * After typing in the companion: restart this same instance on its own display (as [reclaimFocus] does) so that
     * display is the top focused one again and the controller reaches the game, whether or not Android thinks the
     * game's activity is still on top. Waits a moment for the keyboard to go away first.
     */
    private fun returnFocusToGame() {
        val decor = window.decorView
        decor.postDelayed({
            if (resumed && !isFinishing && quickMenu?.isShowing != true) {
                val intent = Intent(this, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                val options = ActivityOptions.makeBasic().setLaunchDisplayId(display?.displayId ?: CompanionPlacement.MAIN_DISPLAY)
                startActivity(intent, options.toBundle())
            }
        }, TEXT_ENTRY_FOCUS_DELAY_MS)
    }

    private val reclaimFocus = Runnable {
        if (resumed && !isFinishing && !topResumed && quickMenu?.isShowing != true) {
            // Restart this same instance on its own display: unlike moveTaskToFront (a no-op
            // when the task is already in front on its display), an activity start makes that
            // display the top focused one, and key events follow it there.
            val intent = Intent(this, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            val options = ActivityOptions.makeBasic().setLaunchDisplayId(display?.displayId ?: CompanionPlacement.MAIN_DISPLAY)
            startActivity(intent, options.toBundle())
        }
    }

    /** Shared by this activity and the companion screen, so the game gets the controller whichever window has focus. */
    private val latestCompanionSnapshot = com.khumam.gbaduo.companion.LatestCompanionSnapshot()
    private val companionDrawQueued = java.util.concurrent.atomic.AtomicBoolean(false)
    private val companionHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val directionMask = com.khumam.gbaduo.emu.GbaKeys.UP or com.khumam.gbaduo.emu.GbaKeys.DOWN or com.khumam.gbaduo.emu.GbaKeys.LEFT or com.khumam.gbaduo.emu.GbaKeys.RIGHT

    // Drawn while a direction is held too (walking): the game thread already sends fewer snapshots then.
    private fun requestCompanionDraw() {
        if (!::input.isInitialized) return
        if (!companionDrawQueued.compareAndSet(false, true)) return
        companionHandler.post {
            companionDrawQueued.set(false)
            if (!isFinishing) latestCompanionSnapshot.take()?.let {
                syncSingleScreenDisplayOptions()
                companionScreen?.update(it)
            }
        }
    }

    private fun handleKeyEvent(event: KeyEvent): Boolean = handleKey(event, fromAxes = false)

    /** [fromAxes]: made by [padInput] from a controller's axes, not a key the controller sent itself. */
    private fun handleKey(event: KeyEvent, fromAxes: Boolean): Boolean {
        if (!fromAxes) padInput.onKey(event)
        val down = when (event.action) {
            KeyEvent.ACTION_DOWN -> true
            KeyEvent.ACTION_UP -> false
            else -> return false
        }
        if (companionOverlay?.isShowing == true) return overlayKey(event, down)
        rewindScreen?.takeIf { it.isShowing }?.let {
            return it.onKey(com.khumam.gbaduo.controls.PadInput.codeOf(event), down, event.repeatCount)
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (down && event.repeatCount == 0) showQuickMenu()
            return true
        }
        if (!::input.isInitialized) return false
        switchPadFor(event)
        return when (val result = input.onKey(com.khumam.gbaduo.controls.PadInput.codeOf(event), down, event.repeatCount)) {
            com.khumam.gbaduo.emu.KeyResult.Ignored -> false
            com.khumam.gbaduo.emu.KeyResult.Consumed -> { requestCompanionDraw(); true }
            is com.khumam.gbaduo.emu.KeyResult.Action -> {
                if (result.action == com.khumam.gbaduo.controls.HotkeyAction.QUICK_MENU) showQuickMenu()
                else if (result.action == com.khumam.gbaduo.controls.HotkeyAction.SMOOTHING) toggleSmoothing()
                else if (result.action == com.khumam.gbaduo.controls.HotkeyAction.SIXTY_FPS) toggleSixtyFps()
                else if (result.action == com.khumam.gbaduo.controls.HotkeyAction.COMPANION) {
                    // SS: the second frame trades the companion for the DS screen; with no pack, the DS screens swap.
                    val host = singleScreen
                    if (host == null || dsScreens == null) toggleCompanion()
                    else if (host.companionPackShowing) host.toggleCompanionShowing() else dsScreens?.swapMain()
                }
                else {
                    if (result.action == com.khumam.gbaduo.controls.HotkeyAction.EXIT || result.action == com.khumam.gbaduo.controls.HotkeyAction.CHEATS ||
                        result.action == com.khumam.gbaduo.controls.HotkeyAction.ACHIEVEMENTS ||
                        (result.action == com.khumam.gbaduo.controls.HotkeyAction.REWIND && rewindScreen != null)) {
                        input.releaseAll(); padInput.releaseAll(); singleScreen?.releaseControls()
                    }
                    hotkeys?.perform(result.action)
                }
                true
            }
        }
    }

    /**
     * A key from a controller with a setup of its own (Settings > Controller) switches the game to that setup, and a
     * key from one without switches back to Any controller's. Says so for a moment when it changes.
     */
    private fun switchPadFor(event: KeyEvent) {
        val id = com.khumam.gbaduo.controls.PadProfiles.idOf(event.device) ?: return
        val use = id.takeIf { ControlPrefs.hasPad(this, it) }
        if (use == activePad) return
        activePad = use
        input.useScheme(ControlPrefs.load(this, Console.current, use).forConsole(Console.current))
        val name = event.device?.name ?: return
        playerNotes?.show(getString(if (use != null) R.string.controls_pad_switched_own else R.string.controls_pad_switched_any, name))
    }

    /** N64: where this game's cheats are kept, for its 60 fps codes; null on other consoles. */
    private var sixtyFpsCheats: com.khumam.gbaduo.cheats.CheatStore? = null
    private var sixtyFpsCrc = 0L

    /** The quick menu's row; the game is paused while it is worked out. */
    private fun sixtyFpsLabel(): String {
        val sixty = com.khumam.gbaduo.n64.SixtyFps
        val mode = com.khumam.gbaduo.n64.HfrNative.mode()
        val codes = sixtyFpsCheats?.load()?.cheats.orEmpty().filter(sixty::isCheat)
        return when {
            mode != sixty.NONE -> if (sixty.isOn(mode)) "60 fps: On" else "60 fps: Off"
            emu.sixtyFps?.isOcarina == true && !hardcore && codes.none { it.enabled } ->
                emu.sixtyFps?.ocarina.let { if (it == null || it == 0) "30 / 60 fps: Off" else "30 / 60 fps: $it (cheat)" }
            codes.isEmpty() || hardcore -> "60 fps: Not set up for this game"
            else -> if (codes.any { it.enabled }) "60 fps: On (cheat)" else "60 fps: Off (cheat)"
        }
    }

    /**
     * Real 60 fps on or off mid-game (see SixtyFps): the hotkey, or the quick menu with [done] to call when finished.
     * The patch's switch is a setting of the game's own, so hardcore doesn't block it; a cheat code it does.
     */
    private fun toggleSixtyFps(done: (() -> Unit)? = null) {
        val session = if (::emu.isInitialized) emu.sixtyFps else null
        if (session == null) {
            playerNotes?.show("60 fps is for N64 games")
            done?.invoke()
            return
        }
        session.toggle { mode ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (mode == com.khumam.gbaduo.n64.SixtyFps.NONE && session.isOcarina && !hardcore) {
                    if (done != null) showOcarinaFps(done) else toggleOcarinaFps()
                } else if (mode == com.khumam.gbaduo.n64.SixtyFps.NONE) toggleSixtyFpsCheats(done)
                else {
                    playerNotes?.show(if (com.khumam.gbaduo.n64.SixtyFps.isOn(mode)) "60 fps on" else "60 fps off")
                    done?.invoke()
                }
            }
        }
    }

    /** The hotkey in the unpatched Ocarina of Time: its cheat off, or on at the last chosen frame rate. */
    private fun toggleOcarinaFps() {
        val on = emu.sixtyFps?.ocarina != 0 ||
            sixtyFpsCheats?.load()?.cheats.orEmpty().any { it.enabled && com.khumam.gbaduo.n64.SixtyFps.isCheat(it) }
        setOcarinaFps(if (on) 0 else com.khumam.gbaduo.n64.SixtyFps.ocarinaChoice(this))
    }

    private fun setOcarinaFps(fps: Int) {
        // A "60 fps" code of the player's own would fight with it over the same memory.
        sixtyFpsCheats?.let { store ->
            var list = store.load()
            val own = list.cheats.filter { it.enabled && com.khumam.gbaduo.n64.SixtyFps.isCheat(it) }
            if (own.isNotEmpty()) {
                own.forEach { list = list.toggle(it.id) }
                store.save(list)
                emu.cheats.request(list.active())
            }
        }
        com.khumam.gbaduo.n64.SixtyFps.saveOcarina(this, sixtyFpsCrc, fps)
        emu.sixtyFps?.ocarina = fps
        val settings = com.khumam.gbaduo.n64.N64Settings
        playerNotes?.show(when {
            fps == 0 -> "$ORIGINAL_FPS fps (original)"
            fps == 30 || emu.sixtyFps?.fastProcessor == true -> "$fps fps on"
            settings.current(this, settings.CPU).id == "normal" -> "30 fps on. 60 needs N64 processor speed at Auto or 2x"
            else -> "30 fps on. Restart the game for 60"
        })
    }

    private fun showOcarinaFps(done: () -> Unit) {
        val rates = intArrayOf(0, 30, 60)
        val names = arrayOf("Off: the original $ORIGINAL_FPS fps", "30 fps: enemies act up to 1.5x as fast", "60 fps: enemies act up to 3x as fast")
        AlertDialog.Builder(this)
            .setTitle("30 / 60 fps cheat")
            .setSingleChoiceItems(names, rates.indexOf(emu.sixtyFps?.ocarina ?: 0)) { dialog, which ->
                setOcarinaFps(rates[which])
                dialog.dismiss()
            }
            .setNeutralButton("About") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("30 / 60 fps cheat")
                    .setMessage("Works on the normal Ocarina of Time (USA 1.0). Walking, jumps and the time of day keep their speed.\n\n" +
                        "It goes back to $ORIGINAL_FPS fps by itself in cutscenes and conversations, during countdowns and minigames, " +
                        "at bosses, while you target an enemy, swim, ride or crawl, and with bombs, sticks, the hookshot or the boomerang out.\n\n" +
                        "Enemies you aren't targeting, timed torches and timed switches still run fast. Turn it off for those " +
                        "with the \"Toggle 60 fps\" hotkey.\n\nIt is a cheat, so hardcore mode blocks it.")
                    .setPositiveButton("OK", null)
                    .show()
            }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener { done() }
            .show()
    }

    private fun toggleSixtyFpsCheats(done: (() -> Unit)?) {
        val store = sixtyFpsCheats
        var list = store?.load() ?: com.khumam.gbaduo.cheats.CheatList.EMPTY
        val codes = list.cheats.filter(com.khumam.gbaduo.n64.SixtyFps::isCheat)
        when {
            store == null || codes.isEmpty() -> {
                if (done != null) {
                    showSixtyFpsHelp(done)
                    return
                }
                playerNotes?.show("No 60 fps patch or cheat for this game (see the quick menu)")
            }
            hardcore -> playerNotes?.show(getString(R.string.hardcore_blocked))
            else -> {
                val on = codes.none { it.enabled }
                codes.filter { it.enabled != on }.forEach { list = list.toggle(it.id) }
                store.save(list)
                emu.cheats.request(list.active())
                playerNotes?.show(if (on) "60 fps on" else "60 fps off")
            }
        }
        done?.invoke()
    }

    /** What a game needs for it, when it has neither. */
    private fun showSixtyFpsHelp(done: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("60 fps")
            .setMessage("Each game needs its own patch or code.\n\n" +
                "Ocarina of Time (USA 1.0): the normal game has a 30 / 60 fps cheat here once it is running. For 60 fps at the " +
                "right speed everywhere, patch your ROM with OoT HFR and add the new file to your library.\n\n" +
                "Other games: add a cheat with \"60 fps\" in its name under Cheats. This row and the hotkey then switch it.")
            .setPositiveButton("OK", null)
            .setNeutralButton("Open OoT HFR") { _, _ ->
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(com.khumam.gbaduo.n64.SixtyFps.PATCH_PAGE))) }
            }
            .setOnDismissListener { done() }
            .show()
    }

    /** The views frame smoothing runs on: the game's, and the DS's other screens. */
    private fun smoothingViews(gameView: GameView): List<GameView> = listOf(gameView) + (dsScreens?.extras ?: emptyList())

    private fun smoothingLabel(): String {
        val settings = com.khumam.gbaduo.emu.SmoothingSettings
        return if (settings.enabled(this, Console.current)) "Frame smoothing: On (${settings.rate(this)} fps)"
        else "Frame smoothing: Off"
    }

    /**
     * Frame smoothing on or off for this console, at once and mid-game: the hotkey, the quick menu and the
     * single-screen Smooth button. Only the finished picture changes, so hardcore achievements are unaffected.
     */
    private fun toggleSmoothing(notice: Boolean = true) {
        val gameView = findViewById<GameView>(R.id.game_view) ?: return
        val settings = com.khumam.gbaduo.emu.SmoothingSettings
        val on = !settings.enabled(this, Console.current)
        settings.setEnabled(this, Console.current, on)
        settings.apply(this, smoothingViews(gameView))
        singleScreen?.setSmoothingShown(on)
        if (notice && settings.notice(this)) playerNotes?.show(if (on) "Frame smoothing on" else "Frame smoothing off")
    }

    /**
     * Frame smoothing's own screen from the quick menu: off, or on at 60, 90 or 120 fps, each picked directly, and
     * the game type (Auto, 2D or 3D: which smoothing this game gets) and how bold the motion matching is. Applies at
     * once; [done] when closed.
     */
    private fun showSmoothingMenu(done: () -> Unit) {
        val gameView = findViewById<GameView>(R.id.game_view) ?: return done()
        val settings = com.khumam.gbaduo.emu.SmoothingSettings
        val on = settings.enabled(this, Console.current)
        val rate = settings.rate(this)
        fun choose(enable: Boolean, newRate: Int) {
            settings.setEnabled(this, Console.current, enable)
            if (enable) settings.setRate(this, newRate)
            settings.apply(this, smoothingViews(gameView))
            singleScreen?.setSmoothingShown(enable)
            done()
        }
        val rows = ArrayList<Pair<String, () -> Unit>>()
        rows += (if (!on) "▶ Off" else "Off") to { choose(false, rate) }
        for (r in settings.rates.sortedDescending()) {
            val label = "On: $r fps"
            rows += (if (on && r == rate) "▶ $label" else label) to { choose(true, r) }
        }
        val strength = settings.strength(this)
        val mode = settings.mode(this)
        val modeLabel = if (mode == 0) "Auto (${if (settings.sprites(this)) "2D" else "3D"})" else settings.modes[mode]
        rows += "Game type: $modeLabel" to {
            settings.setMode(this, (mode + 1) % settings.modes.size)
            settings.apply(this, smoothingViews(gameView))
            showSmoothingMenu(done)
        }
        if (!settings.sprites(this)) {
            val look = settings.look(this)
            rows += "3D look: ${settings.looks[look]}" to {
                settings.setLook(this, (look + 1) % settings.looks.size)
                settings.apply(this, smoothingViews(gameView))
                android.widget.Toast.makeText(this, if (look == 0) "Crisp: the real frame wherever the in-between guess is unsure"
                    else "Smooth: every in-between picture is guessed", android.widget.Toast.LENGTH_SHORT).show()
                showSmoothingMenu(done)
            }
            val aggressive = settings.aggressive(this)
            rows += "Aggressive smoothing (test): ${if (aggressive) "On" else "Off"}" to {
                settings.setAggressive(this, !aggressive)
                settings.apply(this, smoothingViews(gameView))
                android.widget.Toast.makeText(this, if (!aggressive) "Smooths over everything, glitches included: to compare"
                    else "Back to the normal smoothing", android.widget.Toast.LENGTH_SHORT).show()
                showSmoothingMenu(done)
            }
            if (Console.current == Console.N64) {
                val camera = settings.camera(this)
                rows += "Follow game camera: ${if (camera) "On" else "Off"}" to {
                    settings.setCamera(this, !camera)
                    settings.apply(this, smoothingViews(gameView))
                    android.widget.Toast.makeText(this, if (!camera) "Uses the game's own camera turns (needs Renderer: GLideN64)"
                        else "Motion guessed from the pictures only", android.widget.Toast.LENGTH_SHORT).show()
                    showSmoothingMenu(done)
                }
            }
        }
        rows += "Motion matching: ${settings.strengths[strength]}" to {
            settings.setStrength(this, (strength + 1) % settings.strengths.size)
            settings.apply(this, smoothingViews(gameView))
            showSmoothingMenu(done)
        }
        rows += "Back" to done
        val focus = if (!on) 0 else 1 + settings.rates.sortedDescending().indexOf(rate).coerceAtLeast(0)
        PixelMenuDialog(this, "Frame smoothing", rows, focusIndex = focus).apply { setOnCancelListener { done() } }.show()
    }

    /** Puts the companion over the game, hidden until the hotkey or the quick menu calls it up. */
    private fun showOverlayTarget(controller: CompanionController) {
        val gameView = findViewById<GameView>(R.id.game_view)
        val root = gameView.parent as ViewGroup
        val overlay = CompanionOverlay(this, controller, onDismiss = ::hideCompanion)
        root.addView(overlay, root.indexOfChild(gameView) + 1, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        companionOverlay = overlay
        quickMenu?.onShowCompanion = ::showCompanion
    }

    /** The overlay's hotkey: up when hidden, away when up. Nothing to do when the companion has a screen of its own. */
    private fun toggleCompanion() {
        if (companionOverlay?.isShowing == true) hideCompanion() else showCompanion()
    }

    /** Pauses the game while the companion is up: it is read and tapped, the game can't be seen. */
    private fun showCompanion() {
        val overlay = companionOverlay ?: return
        if (overlay.isShowing) return
        if (::input.isInitialized) input.releaseAll()
        padInput.releaseAll()
        // The companion sits under the touch controller in the view stack, so the controller steps aside.
        touchController?.visibility = View.GONE
        emu.paused = true
        overlay.show()
        emu.requestSnapshot()
    }

    private fun hideCompanion() {
        val overlay = companionOverlay ?: return
        if (!overlay.isShowing) return
        overlay.hide()
        touchController?.visibility = View.VISIBLE
        if (::input.isInitialized) input.releaseAll()
        padInput.releaseAll()
        emu.paused = !resumed
    }

    /** Lifts held keys first, so nothing stays pressed while the menu has the focus. */
    private fun openQuickMenu() {
        touchController?.releaseAll()
        showQuickMenu()
    }

    /**
     * Buttons while the companion is over the game (touch only): Back and the companion hotkey put it away, nothing
     * else does anything. The input mapper still sees every key, so a hotkey combo is recognised and nothing is left held.
     */
    private fun overlayKey(event: KeyEvent, down: Boolean): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (down && event.repeatCount == 0) hideCompanion()
            return true
        }
        if (!::input.isInitialized) return true
        val result = input.onKey(com.khumam.gbaduo.controls.PadInput.codeOf(event), down, event.repeatCount)
        if (result is KeyResult.Action && result.action == HotkeyAction.COMPANION) hideCompanion()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        handleKeyEvent(event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        handleKeyEvent(event) || super.onKeyUp(keyCode, event)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Any button closes the set complete popup early; the press still reaches the game.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) achievementPopups?.closeSetComplete()
        return (singleScreen != null && handleKeyEvent(event)) || super.dispatchKeyEvent(event)
    }

    /**
     * A controller's sticks, hat and triggers. An N64 or PSP game takes the sticks as analog; every game gets the hat (an Xbox
     * pad's d-pad) and the triggers as keys, and the left stick as a d-pad when the console has no analog stick.
     */
    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        // On the rewind screen the stick is a d-pad, on the N64 too.
        val analog = com.khumam.gbaduo.n64.N64Analog.onMotion(event) && rewindScreen?.isShowing != true
        val changes = padInput.onMotion(event, useStick = !analog) ?: return analog || super.dispatchGenericMotionEvent(event)
        val now = android.os.SystemClock.uptimeMillis()
        for ((code, down) in changes) {
            val action = if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
            handleKey(KeyEvent(now, now, action, code, 0, 0, event.deviceId, 0, 0, android.view.InputDevice.SOURCE_GAMEPAD), fromAxes = true)
        }
        return true
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        topResumed = isTopResumedActivity
    }

    private fun showQuickMenu() {
        // A slow document provider must not trap the player on the loading screen.
        if (singleScreen != null && quickMenu == null) {
            finish()
            return
        }
        if (quickMenu?.isShowing == true) return
        rewindScreen?.cancel()
        if (::input.isInitialized) input.releaseAll()
        padInput.releaseAll()
        com.khumam.gbaduo.n64.N64Analog.releaseAll()
        singleScreen?.releaseControls()
        quickMenu?.show()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        singleScreen?.releaseControls()
        singleScreen?.requestLayout()
        singleScreen?.post { if (!isDestroyed) SingleScreenWindows.hideBars(this) }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // A key released after focus moved elsewhere would never reach us and stay held.
        if (!hasFocus && ::input.isInitialized) input.releaseAll()
        if (!hasFocus) padInput.releaseAll()
        if (!hasFocus) rewindScreen?.release()
        if (!hasFocus) com.khumam.gbaduo.n64.N64Analog.releaseAll()
        if (!hasFocus) singleScreen?.releaseControls()
    }

    /** True while the second screen's companion is put away because the game left the foreground (Home). */
    private var companionAway = false

    /** Home or the menu button: the game goes to the background, so the companion goes with it instead of staying on the other screen. */
    override fun onStop() {
        companionPresentation?.let { it.hide(); companionAway = true }
        companionActivity?.activity?.let { it.moveTaskToBack(true); companionAway = true }
        super.onStop()
    }

    /** Back in the foreground: bring the companion back. */
    override fun onStart() {
        super.onStart()
        if (!companionAway) return
        companionAway = false
        try {
            companionPresentation?.show()
        } catch (e: WindowManager.InvalidDisplayException) {
            Log.w("PlayerActivity", "Companion screen unavailable after returning", e)
        }
        companionActivity?.let { CompanionActivity.raise(this, it) }
    }

    /** RetroArch's cheat database folder for the game's own platform (a GB game gets GB cheats, not GBA ones). */
    private fun retroArchCheats(platform: Platform) = com.khumam.gbaduo.cheats.RetroArchCheats(
        folder = when (platform) {
            Platform.GBC -> "Nintendo - Game Boy Color"
            Platform.GB -> "Nintendo - Game Boy"
            else -> platform.console.retroArchCheatFolder
        },
        platformLabel = platform.label,
        cacheDir = cacheDir,
    )

    /** Waiting for the file picker the Cheats screen opened. */
    private var cheatFileCallback: ((String?) -> Unit)? = null

    private fun pickCheatFile(onText: (String?) -> Unit) {
        cheatFileCallback = onText
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*" // .cht has no MIME type of its own
        }
        runCatching { startActivityForResult(intent, REQUEST_PICK_CHEATS) }.onFailure {
            cheatFileCallback = null
            Toast.makeText(this, "No file picker is available.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_PICK_CHEATS) return
        val callback = cheatFileCallback ?: return
        cheatFileCallback = null
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) { callback(null); return }
        Thread {
            val text = runCatching {
                contentResolver.openInputStream(uri)?.use { com.khumam.gbaduo.cheats.ChtFile.readCapped(it) }
            }.getOrNull()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (text == null) Toast.makeText(this, "That file couldn't be read.", Toast.LENGTH_LONG).show()
                callback(text)
            }
        }.start()
    }

    /** When this screen last came to the front, for the playtime total; 0 while it is not in front. */
    private var resumedAtMs = 0L

    /** This game's play time so far, the stretch since it came to the front included. */
    private fun currentGamePlaytime(): Long {
        val name = intent.getStringExtra(EXTRA_ROM_FILE_NAME) ?: return 0L
        val current = if (resumedAtMs != 0L) SystemClock.elapsedRealtime() - resumedAtMs else 0L
        return GameMarksStore.gamePlaytime(this, name) + current
    }

    override fun onPause() {
        resumed = false
        if (resumedAtMs != 0L) {
            val played = SystemClock.elapsedRealtime() - resumedAtMs
            GameMarksStore.addPlaytime(this, played)
            intent.getStringExtra(EXTRA_ROM_FILE_NAME)?.let { GameMarksStore.addGamePlaytime(this, it, played) }
            resumedAtMs = 0L
        }
        super.onPause()
        if (::emu.isInitialized) {
            emu.paused = true
            emu.requestAutoSave() // the app may be killed while in the background, so don't wait for onDestroy
        }
        singleScreen?.releaseControls()
        if (singleScreen != null) {
            if (::input.isInitialized) input.releaseAll()
            padInput.releaseAll()
            findViewById<GameView>(R.id.game_view).onPause()
            dsScreens?.liftStylus()
            dsScreens?.onPause()
        }
        saveMirror?.requestOut()
    }

    override fun onResume() {
        super.onResume()
        if (startAgain) {
            startAgain = false
            recreate()
            return
        }
        resumed = true
        resumedAtMs = SystemClock.elapsedRealtime()
        if (::emu.isInitialized) emu.paused = quickMenu?.isShowing == true || companionOverlay?.isShowing == true || rewindScreen?.isShowing == true
        refreshWritePermission?.invoke()
        if (singleScreen != null) {
            findViewById<GameView>(R.id.game_view).onResume()
            dsScreens?.onResume()
        }
    }

    /**
     * N64 with a texture pack for this game: says so while the pack loads (a big one can take a minute, with nothing
     * on screen), or, with ParaLLEl-RDP, that packs need GLideN64.
     */
    private fun showN64TextureNote() {
        val settings = com.khumam.gbaduo.n64.N64Settings
        if (settings.safeStart || settings.current(this, settings.TEXTURES).id != "on") return
        val name = com.khumam.gbaduo.n64.N64Textures.lastGame(this) ?: return
        val pack = com.khumam.gbaduo.n64.N64Textures.installed(this).firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return
        if (settings.renderer(this) == "parallel") {
            Toast.makeText(this, "This game has a texture pack, but packs need Renderer: GLideN64 (N64 graphics in the quick menu).",
                Toast.LENGTH_LONG).show()
            return
        }
        val pad = (16 * resources.displayMetrics.density).toInt()
        val note = android.widget.TextView(this).apply {
            text = "Loading the texture pack (${pack.bytes / (1024 * 1024)} MB)…\nA big pack can take a minute the first time."
            setTextColor(android.graphics.Color.WHITE)
            setBackgroundColor(0xDD000000.toInt())
            textSize = 16f
            gravity = android.view.Gravity.CENTER
            setPadding(pad * 2, pad, pad * 2, pad)
        }
        addContentView(note, android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER))
        val started = android.os.SystemClock.elapsedRealtime()
        val check = object : Runnable {
            override fun run() {
                if (isDestroyed) return
                if (::emu.isInitialized && emu.framesRun >= 2) {
                    (note.parent as? android.view.ViewGroup)?.removeView(note)
                    val seconds = (android.os.SystemClock.elapsedRealtime() - started) / 1000
                    if (seconds >= 3) Toast.makeText(this@PlayerActivity, "Texture pack loaded in $seconds s", Toast.LENGTH_SHORT).show()
                } else note.postDelayed(this, 250)
            }
        }
        note.postDelayed(check, 250)
    }

    override fun onDestroy() {
        if (com.khumam.gbaduo.transfer.PlayingGame.now === playing) com.khumam.gbaduo.transfer.PlayingGame.now = null
        singleScreenActions?.close()
        startupTasks?.close()
        singleScreen?.close()
        companionScreen?.close()
        achievementPopups?.detach()
        achievementIndicators?.detach()
        playerNotes?.remove()
        perfOverlay?.detach()
        if (::emu.isInitialized) {
            emu.shutdown()
            emu.join(1000)
        }
        if (Console.current == Console.N64) com.khumam.gbaduo.n64.N64Settings.started(this)
        if (::audioOut.isInitialized && (!BuildConfig.SINGLE_SCREEN || !::emu.isInitialized)) audioOut.release()
        if (!::emu.isInitialized || !emu.isAlive) { romMount?.close(); discMount?.close() }
        window.decorView.removeCallbacks(reclaimFocus)
        companionPresentation?.dismiss()
        companionOverlay?.destroy()
        companionActivity?.let(CompanionActivity::close)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_ROM_URI = "rom_uri"
        const val EXTRA_ROM_FILE_NAME = "rom_file_name"
        /** The game's [Console] id, when the caller knows it (the library does); else the file name decides. */
        const val EXTRA_CONSOLE = "console"
        private const val FOCUS_CHECK_DELAY_MS = 400L
        /** Ocarina of Time's own frame rate. */
        private const val ORIGINAL_FPS = 20
        /** How long an N64 game must run before its start counts as good (see N64Settings.beginStart). */
        private const val N64_STARTED_MS = 15_000L
        private const val REQUEST_PICK_CHEATS = 4107
        private const val TEXT_ENTRY_FOCUS_DELAY_MS = 250L
    }
}
