package desktop

import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import com.khumam.gbaduo.companion.CatalogPack
import com.khumam.gbaduo.companion.Fetch
import com.khumam.gbaduo.companion.PackCatalog
import com.khumam.gbaduo.companion.PackDownloader
import com.khumam.gbaduo.companion.PackInstaller
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.library.artwork.UrlHttp
import com.khumam.gbaduo.library.ui.Appearance
import java.awt.FileDialog
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.beans.PropertyChangeListener
import java.io.File
import javax.swing.JFileChooser
import javax.swing.JOptionPane
import javax.swing.UIManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * With no arguments the library; with a ROM's path that game, and `--fullscreen` to fill the screen with it: what
 * Playnite and other launchers call (`--fullscreen "{ImagePath}"`). The program ends when the game does. Each game runs in a process of its own, because every
 * console's native library has the same function names and a process can hold only one of them.
 */
fun main(args: Array<String>) {
    // On a PC with two graphics cards, draw with the strong one.
    System.setProperty("skiko.gpu.priority", "discrete")
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) } // Windows' own file windows
    Appearance.load(AppFiles.context)
    val rom = args.firstOrNull { !it.startsWith("--") }
    if (rom != null) play(File(rom), fullscreen = "--fullscreen" in args) else library()
}

private val icon by lazy {
    BitmapPainter(Library::class.java.getResourceAsStream("/icon.png")!!.use { org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()) }.toComposeImageBitmap())
}

private fun library() = application {
    val scope = rememberCoroutineScope()
    var games by remember { mutableStateOf<List<Game>?>(null) }
    var packs by remember { mutableStateOf<Map<Game, PackManifest>>(emptyMap()) }
    var message by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        val (found, matched) = withContext(Dispatchers.IO) {
            val list = Library.games()
            list to list.mapNotNull { game -> game.pack()?.let { game to it } }.toMap()
        }
        games = found
        packs = matched
    }
    LaunchedEffect(Unit) { refresh() }
    var menu by remember { mutableStateOf<MenuPage?>(null) }
    val settings = remember { Settings({ menu = it }, { message = it }) { scope.launch { refresh() } } }
    remember { android.widget.Toast.show = { message = it } }

    Window(::exitApplication, rememberWindowState(size = DpSize(1180.dp, 760.dp), position = WindowPosition(Alignment.Center)), title = "Vintage Duo Plus", icon = icon,
        onPreviewKeyEvent = { event -> menu?.onKey(event) ?: false }) {
        LibraryScreen(
            games, packs, message,
            onAddFolder = {
                val chooser = JFileChooser().apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY; dialogTitle = "Choose a game folder" }
                if (chooser.showOpenDialog(window) == JFileChooser.APPROVE_OPTION) {
                    Library.folders += chooser.selectedFile
                    scope.launch { refresh() }
                }
            },
            onImportPack = {
                val dialog = FileDialog(null as Frame?, "Choose a companion pack (.zip)").apply { file = "*.zip"; isVisible = true }
                dialog.files.firstOrNull()?.let { zip ->
                    scope.launch {
                        message = withContext(Dispatchers.IO) {
                            runCatching { "Installed ${PackInstaller.install(zip, AppFiles.packsDir).name}" }.getOrElse { it.message }
                        }
                        refresh()
                    }
                }
            },
            onSettings = { settings.show() },
            onGetPack = { game ->
                scope.launch {
                    message = "Looking for a pack for ${game.title}…"
                    message = withContext(Dispatchers.IO) { download(game) }
                    refresh()
                }
            },
            onPlay = { game -> launchPlayer(game.file); message = "Playing ${game.title}" },
        )
        menu?.let { MenuWindow(it, onOutside = it.back) }
    }
}

/** Gets the first pack the catalogs list for [game] and says how it went. Blocking. */
private fun download(game: Game): String {
    val downloader = PackDownloader(UrlHttp(), AppFiles.packsDir, AppFiles.downloads)
    val list: List<CatalogPack> = when (val catalog = downloader.catalog()) {
        is Fetch.Ok -> catalog.value
        is Fetch.Failed -> return "Couldn't reach the pack list. Check your connection."
    }
    val pack = PackCatalog.forGame(list, game.gameCode, game.crc32).firstOrNull() ?: return "There is no pack for ${game.title} yet."
    return when (val result = downloader.install(pack)) {
        is Fetch.Ok -> "Installed ${result.value.name}"
        is Fetch.Failed -> "Couldn't install ${pack.title}: ${result.reason.name.lowercase().replace('_', ' ')}"
    }
}

private fun launchPlayer(rom: File) {
    // Installed, the program starts itself again; from the sources, the same Java does.
    val installed = System.getProperty("jpackage.app-path")
    val command = if (installed != null) listOf(installed) else listOf(
        File(System.getProperty("java.home"), "bin/java").path,
        "-Djava.library.path=" + System.getProperty("java.library.path"),
        "-cp", System.getProperty("java.class.path"), "desktop.MainKt")
    ProcessBuilder(command + rom.absolutePath).inheritIO().start()
}

private fun play(rom: File, fullscreen: Boolean) {
    val game = runCatching { Library.read(rom) }.getOrNull() ?: run {
        JOptionPane.showMessageDialog(null, "This game can't be played here:\n$rom", "Vintage Duo Plus", JOptionPane.ERROR_MESSAGE)
        return
    }
    Emulator.prepare(game)
    application {
        val session = remember { Session(game, game.pack()).also { it.fullscreen = fullscreen; it.start() } }
        LaunchedEffect(Unit) { while (true) { delay(500); session.clearNote() } }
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
        val below = session.place == CompanionPlace.BELOW || session.place == CompanionPlace.AUTO
        // Tall enough for both, without going past the taskbar.
        val tallest = remember { minOf(1000, GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds.height) }
        val state = rememberWindowState(
            placement = if (fullscreen) WindowPlacement.Fullscreen else WindowPlacement.Floating,
            size = when {
                !session.hasPack || session.place == CompanionPlace.WINDOW -> DpSize(880.dp, 700.dp)
                below -> DpSize((tallest * 0.62f).dp, tallest.dp)
                else -> DpSize(1240.dp, 610.dp)
            },
            position = WindowPosition(Alignment.Center))
        LaunchedEffect(session.fullscreen) {
            state.placement = if (session.fullscreen) WindowPlacement.Fullscreen else WindowPlacement.Floating
        }
        Window(quit, state, title = session.title, icon = icon) { PlayerScreen(session) }
        if (session.companionShown && session.place == CompanionPlace.WINDOW) {
            Window({ session.choose(CompanionPlace.AUTO) }, rememberWindowState(size = DpSize(640.dp, 590.dp)),
                title = "${session.title}: companion", icon = icon) { Companion(session) }
        }
    }
}
