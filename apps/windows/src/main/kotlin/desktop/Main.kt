package desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.*
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.library.ui.Appearance
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.beans.PropertyChangeListener
import java.io.File
import javax.swing.JOptionPane
import javax.swing.UIManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.system.exitProcess

/**
 * With no arguments the library; with a ROM's path that game, and `--fullscreen` to fill the screen with it: what
 * Playnite and other launchers call (`--fullscreen "{ImagePath}"`; `--window` for a window whatever the settings say). The program ends when the game does. Each game runs in a process of its own, because every
 * console's native library has the same function names and a process can hold only one of them.
 */
fun main(args: Array<String>) {
    // On a PC with two graphics cards, draw with the strong one.
    System.setProperty("skiko.gpu.priority", "discrete")
    // Before the window and the game's own thread both ask for it: the second would go on while the first still loads it.
    org.jetbrains.skiko.Library.load()
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) } // Windows' own file windows
    Appearance.load(AppFiles.context)
    val told = AutoHdr.prepare()
    AppFiles.showRewindPictures()
    val rom = args.firstOrNull { !it.startsWith("--") }
    if (rom != null) play(File(rom), fullscreen = "--fullscreen" in args || KeptWindow.gamesFullscreen && "--window" !in args,
        note = args.firstOrNull { it.startsWith(NOTE) }?.removePrefix(NOTE)) else library(told)
}

private val icon by lazy {
    BitmapPainter(Library::class.java.getResourceAsStream("/icon.png")!!.use { org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()) }.toComposeImageBitmap())
}

private enum class LibraryPage { GAMES, SETTINGS, PACKS }

private fun library(told: String?) {
    // Never locked out: if opening in full screen brought the program down the last time, it opens in a window.
    val failed = KeptWindow.opening
    val fullscreen = KeptWindow.libraryFullscreen && !failed
    KeptWindow.opening = fullscreen
    library(fullscreen, if (failed) "Full screen closed the app the last time, so it opened in a window." else told)
    KeptWindow.opening = false
}

private fun library(fullscreen: Boolean, notice: String?) = application {
    val scope = rememberCoroutineScope()
    var games by remember { mutableStateOf<List<Game>?>(null) }
    var packs by remember { mutableStateOf<Map<Game, PackManifest>>(emptyMap()) }
    var packsVersion by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<MenuPage?>(null) }
    var page by remember { mutableStateOf(LibraryPage.GAMES) }
    var section by remember { mutableStateOf(0) }
    /** Waiting for the key or button to put an input on. */
    var capture by remember { mutableStateOf<((Int?, Int?) -> Unit)?>(null) }
    var active by remember { mutableStateOf(true) }
    val popups = remember { AchievementPopups() }
    val kept = remember { KeptWindow("library", DpSize(1180.dp, 760.dp), fullscreen) }

    fun open(next: MenuPage?) { capture = null; menu = next }

    suspend fun match() {
        packs = withContext(Dispatchers.IO) { games.orEmpty().mapNotNull { game -> game.pack()?.let { game to it } }.toMap() }
        packsVersion++
    }
    suspend fun refresh() {
        games = withContext(Dispatchers.IO) { Library.games() }
        match()
    }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Packs.installOwn() }; refresh() }
    LaunchedEffect(Unit) {
        message = withContext(Dispatchers.IO) { Updates.outcome() } ?: notice
        if (Updates.installed != null && Updates.atStart && message == null) runCatching { withContext(Dispatchers.IO) { Updates.check() } }.getOrNull()?.let {
            message = "Version ${it.version} is out. Get it in Settings, About."
        }
    }
    LaunchedEffect(Unit) { delay(5_000); KeptWindow.opening = false }
    LaunchedEffect(Unit) { while (true) { delay(500); popups.tick() } }

    val settings = remember {
        Menus.open = ::open
        Menus.current = { menu }
        Settings(::open, { open(null) }, { message = it }, { games.orEmpty() }, { scope.launch { refresh() } },
            { open(null); page = LibraryPage.PACKS }, { capture = it }, popups, ::exitApplication)
    }
    val choices = remember { GameOptions(::open, { message = it }, { scope.launch { match() } }, { games.orEmpty() }) }
    remember {
        android.widget.Toast.show = { message = it }
        com.khumam.gbaduo.player.PixelMenuDialog.open = ::open
    }

    fun play(game: Game) { launchPlayer(game.file, kept.fullscreen || KeptWindow.gamesFullscreen); message = "Playing ${game.title}" }

    fun back() { if (page != LibraryPage.GAMES) page = LibraryPage.GAMES else if (kept.fullscreen) kept.fullscreen = false }

    Window(::exitApplication, kept.state, title = "Vintage Duo Plus", icon = icon, onPreviewKeyEvent = { event ->
        val waiting = capture
        val code = event.awtEventOrNull?.keyCode
        when {
            waiting != null && code != null && event.key != Key.Escape -> { if (event.type == KeyEventType.KeyDown) { capture = null; waiting(code, null) }; true }
            event.type == KeyEventType.KeyDown && popups.close() -> true
            isFullscreenKey(event) -> { kept.fullscreen = !kept.fullscreen; true }
            menu != null -> menu!!.onKey(event)
            event.type == KeyEventType.KeyDown && event.key == Key.Escape -> { back(); true }
            else -> false
        }
    }, onKeyEvent = { event ->
        // A text field that is typed in keeps the ones it uses.
        val direction = when (event.key) {
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            Key.DirectionLeft -> FocusDirection.Left
            Key.DirectionRight -> FocusDirection.Right
            else -> null
        }
        if (direction != null && event.type == KeyEventType.KeyDown && menu == null) Focus.move(direction)
        direction != null
    }) {
        kept.Keep(window)
        DisposableEffect(Unit) {
            window.minimumSize = java.awt.Dimension(420, 420)
            val focus = object : java.awt.event.WindowAdapter() {
                override fun windowActivated(e: java.awt.event.WindowEvent) { active = true; Pad.wanted = true }
                override fun windowDeactivated(e: java.awt.event.WindowEvent) { active = false; Pad.wanted = false }
            }
            window.addWindowListener(focus)
            var held = 0
            fun press(new: Int) = menu?.onPad(new) ?: if (new and Pad.B != 0) { if (page != LibraryPage.GAMES) page = LibraryPage.GAMES else Unit } else Focus.onPad(new)
            val repeat = PadRepeat(::press)
            // A game that is played has the controller; coming back from it isn't news.
            var told: Pad.Device? = null
            Pad.watch({ device -> if (device != null && device != told) { told = device; message = "${Pads.name(device.id)} connected" } }) { state ->
                val now = state.pressed or state.leftAsPad
                val new = now and held.inv()
                held = now
                if (active) repeat.follow(new, now) else repeat.stop()
                val waiting = capture
                if (!active || new == 0) Unit
                else if (popups.close()) Unit
                else if (waiting != null) { capture = null; waiting(null, Integer.lowestOneBit(new)) }
                else press(new)
            }
            onDispose { window.removeWindowListener(focus) }
        }
        val import = {
            pickFile("Choose a companion pack (.zip)") { zip -> scope.launch { message = withContext(Dispatchers.IO) { Packs.import(zip) }; match() } }
        }
        when (page) {
            LibraryPage.GAMES -> LibraryScreen(games, packs, message, remember(page, menu) { Appearance.layout(AppFiles.context) }, kept.fullscreen, LibraryActions(
                addFolder = settings::addFolder,
                packs = { page = LibraryPage.PACKS },
                settings = { page = LibraryPage.SETTINGS },
                states = choices::allStates,
                fullscreen = { kept.fullscreen = !kept.fullscreen },
                exit = ::exitApplication,
                options = choices::show,
                changePack = choices::pack,
                play = ::play,
            ), ::open)
            LibraryPage.SETTINGS -> SettingsScreen(settings, section, { section = it }) { page = LibraryPage.GAMES }
            LibraryPage.PACKS -> PacksScreen({ message = it }, { scope.launch { match() } }, import, packsVersion) { page = LibraryPage.GAMES }
        }
        // The library says things in its own bottom line.
        if (page != LibraryPage.GAMES) Box(Modifier.fillMaxSize()) {
            message?.let {
                LaunchedEffect(it) { delay(6_000); message = null }
                Label(it, Modifier.align(Alignment.BottomStart).padding(16.dp).background(Color(Look.theme.ink)).padding(14.dp, 9.dp), size = 13.sp, color = Look.theme.onInk)
            }
            AchievementOverlay(popups)
            popups.complete?.let { SetComplete(it, 2 * 3_600_000L + 5 * 60_000L) { popups.close() } }
        }
        menu?.let { MenuWindow(it, onOutside = it.back) }
    }
}

/** F11, or Alt and Enter. */
private fun isFullscreenKey(event: KeyEvent) =
    event.type == KeyEventType.KeyDown && (event.key == Key.F11 || event.key == Key.Enter && event.isAltPressed)

/** Something for the game's window to say as it opens. */
private const val NOTE = "--note="

private fun launchPlayer(rom: File, fullscreen: Boolean, vararg more: String): Process {
    // Installed, the program starts itself again; from the sources, the same Java does.
    val installed = System.getProperty("jpackage.app-path")
    val command = if (installed != null) listOf(installed) else listOf(
        File(System.getProperty("java.home"), "bin/java").path,
        "-Djava.library.path=" + System.getProperty("java.library.path"),
        "-cp", System.getProperty("java.class.path"), "desktop.MainKt")
    return ProcessBuilder(command + listOfNotNull("--fullscreen".takeIf { fullscreen }, rom.absolutePath) + more).inheritIO().start()
}

private fun play(rom: File, fullscreen: Boolean, note: String?) {
    val game = runCatching { Library.read(rom) }.getOrNull() ?: run {
        val dialog = JOptionPane("This game can't be played here:\n$rom", JOptionPane.ERROR_MESSAGE).createDialog("Vintage Duo Plus")
        Pad.watch({ }) { if (it.pressed != 0) dialog.dispose() }
        dialog.isVisible = true
        return
    }
    Packs.installOwn()
    Emulator.prepare(game)
    var played: Session? = null
    application(exitProcessOnExit = false) {
        val session = remember {
            val pack = game.pack()
            // A guide is over the game, and a second display leaves the window to the game alone.
            val apart = pack != null && (GuideSpec.of(pack.id) != null || SecondDisplay().on && SecondDisplay.others(null).size > 1)
            // Upright with a companion below it, or as wide as the game alone. Each shape remembers its own size.
            val beside = pack != null && !apart && Session.savedPlace() == CompanionPlace.BESIDE
            val below = pack != null && !apart && Session.savedPlace().let { it == CompanionPlace.BELOW || it == CompanionPlace.AUTO }
            val tallest = KeptWindow.bounds().height
            val window = when {
                below -> KeptWindow("player.tall", DpSize((minOf(1000, tallest) * 0.62f).dp, minOf(1000, tallest).dp), fullscreen)
                beside -> KeptWindow("player.wide", DpSize(1240.dp, 610.dp), fullscreen)
                else -> KeptWindow("player", DpSize(880.dp, 700.dp), fullscreen)
            }
            Session(game, pack, window).also { played = it; it.start(); if (note != null) it.say(note) }
        }
        LaunchedEffect(Unit) { while (true) { delay(500); session.tick() } }
        DisposableEffect(Unit) {
            val focus = KeyboardFocusManager.getCurrentKeyboardFocusManager()
            val keys = KeyEventDispatcher(session::onKey)
            val left = PropertyChangeListener { session.away = it.newValue == null }
            focus.addKeyEventDispatcher(keys)
            focus.addPropertyChangeListener("activeWindow", left)
            onDispose { focus.removeKeyEventDispatcher(keys); focus.removePropertyChangeListener("activeWindow", left) }
        }
        val quit = { session.end(); exitApplication() }
        SideEffect { session.onQuit = quit }
        Window(quit, session.window.state, title = session.title, icon = icon) {
            session.window.Keep(window)
            LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(320, 240) }
            LaunchedEffect(Unit) { session.display = { window.graphicsConfiguration?.device } }
            PlayerScreen(session)
        }
        session.second.Screen("${session.title}: companion", { session.useDisplay(false) }) { session.guide?.Whole() ?: Companion(session) }
        if (session.arrangement == CompanionPlace.WINDOW) {
            val beside = remember { KeptWindow("companion", DpSize(640.dp, 590.dp)) }
            Window({ session.choose(CompanionPlace.AUTO) }, beside.state, title = "${session.title}: companion", icon = icon) {
                beside.Keep(window)
                Companion(session)
            }
        }
    }
    // With its saves replaced, the game starts again in a process of its own. This one waits for it: Playnite and other
    // launchers take the game for over when the program they started ends.
    played?.startAgain?.let { said ->
        Pad.wanted = false
        runCatching { launchPlayer(rom, played!!.fullscreen, *listOfNotNull("--window".takeIf { !played!!.fullscreen }, NOTE + said).toTypedArray()).waitFor() }
    }
    exitProcess(0)
}
