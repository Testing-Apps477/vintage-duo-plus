package desktop

import android.content.Context
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import com.khumam.gbaduo.achievements.RetroAchievements
import com.khumam.gbaduo.companion.Actions
import com.khumam.gbaduo.companion.CompanionController
import com.khumam.gbaduo.companion.CompanionMode
import com.khumam.gbaduo.companion.CompanionSettings
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.companion.PackScreen
import com.khumam.gbaduo.companion.PreparedCompanion
import com.khumam.gbaduo.companion.android.AndroidCompanionPlatform
import com.khumam.gbaduo.companion.tree.CompanionTree
import com.khumam.gbaduo.companion.ui.CompanionScreen
import java.awt.GraphicsDevice
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.io.File
import org.json.JSONObject

/**
 * What makes a companion pack a guide, from "guide" in its manifest.json (see plus/MAKING-PACKS.md): it lies over the
 * game instead of beside it. Only this program reads that part.
 */
class GuideSpec private constructor(json: JSONObject) {
    class Panel(val layout: String, val width: Float, val height: Float)

    private fun JSONObject.panel(name: String) =
        getJSONObject(name).run { Panel(getString("layout"), getDouble("width").toFloat(), getDouble("height").toFloat()) }

    val corner = json.panel("corner")
    val warning = if (json.has("warning")) json.panel("warning") else null
    /** The packs it is there instead of. */
    val replaces: Set<String> = json.optJSONArray("replaces")?.map { it.toString() }?.toSet().orEmpty()

    companion object {
        /** Null for a pack that isn't a guide. */
        fun of(id: String): GuideSpec? = runCatching {
            JSONObject(File(AppFiles.packsDir, "$id/manifest.json").readText()).optJSONObject("guide")?.let(::GuideSpec)
        }.getOrNull()
    }
}

/** Where the guide lies over the game. Bottom right belongs to the achievement trackers. */
enum class GuidePlace(val label: String, val across: Float, val down: Float) {
    LEFT("Left", 0f, 0.5f), RIGHT("Right", 1f, 0.5f), TOP_LEFT("Top left", 0f, 0f), TOP_RIGHT("Top right", 1f, 0f), BOTTOM_LEFT("Bottom left", 0f, 1f)
}

/** A guide while its game runs: over the game, or filling a display of its own. UI thread. */
class Guide(private val pack: PackManifest, private val spec: GuideSpec, private val send: (Map<String, Any?>) -> Unit, call: (String, List<Any?>) -> Unit) {
    private class View(val tree: CompanionTree, val platform: AndroidCompanionPlatform, val screen: PackScreen) {
        /** The script has said what is on it. Before that, everything would show at once. */
        var filled by mutableStateOf(false)
        fun fill(values: Map<String, Any?>, warnings: MutableList<String>) { tree.updateFromScript(values, warnings); filled = true }
    }

    private val context = AppFiles.context
    private val prefs = context.getSharedPreferences("guide", Context.MODE_PRIVATE)

    private fun view(manifest: PackManifest, call: (String, List<Any?>) -> Unit): View {
        val folder = File(AppFiles.packsDir, pack.id)
        val sources = PreparedCompanion.load(context, manifest, folder)
        val platform = AndroidCompanionPlatform(folder, (sources.builtIn + sources.styles).flatMap { it.fontFaces })
        val tree = CompanionTree(sources.root, sources.builtIn, sources.styles, platform::loadImage)
        tree.onUiChange = { publish() }
        tree.onCall = call
        CompanionController.logWarnings("styles", tree.warnings)
        return View(tree, platform, manifest.screen)
    }
    private fun view(panel: GuideSpec.Panel, call: (String, List<Any?>) -> Unit) =
        view(pack.copy(layoutFile = panel.layout, screen = PackScreen(panel.width, panel.height)), call)

    private val corner = view(spec.corner, call)
    private val warning = spec.warning?.let { view(it, call) }
    private val whole = view(pack, call)

    var shown by mutableStateOf(prefs.getBoolean("shown", CompanionSettings.mode(context) != CompanionMode.OFF))
        private set
    var place by mutableStateOf(GuidePlace.entries.firstOrNull { it.name == prefs.getString("place", null) } ?: GuidePlace.LEFT)
        private set
    /** Percent. */
    var size by mutableStateOf(prefs.getInt("size", 100))
        private set
    var opacity by mutableStateOf(prefs.getInt("opacity", 100))
        private set
    var warns by mutableStateOf(prefs.getBoolean("warnings", true))
        private set
    /** Whether it goes to a second display whenever there is one, and to which; null for any. */
    var elsewhere by mutableStateOf(prefs.getBoolean("display", false))
        private set
    var wanted by mutableStateOf(prefs.getString("display_name", null))
        private set
    /** The display it fills now; null while it is over the game. */
    var display by mutableStateOf<Display?>(null)
        private set
    /** The script has seen a game being played, so there is something to warn about. */
    private var warnShown by mutableStateOf(false)

    private var earned = ""
    private var failed: Any? = null

    fun show(on: Boolean) { shown = on; prefs.edit().putBoolean("shown", on).apply(); publish() }
    fun put(at: GuidePlace) { place = at; prefs.edit().putString("place", at.name).apply() }
    fun resize(percent: Int) { size = percent; prefs.edit().putInt("size", percent).apply() }
    fun fade(percent: Int) { opacity = percent; prefs.edit().putInt("opacity", percent).apply() }
    fun warn(on: Boolean) { warns = on; prefs.edit().putBoolean("warnings", on).apply() }
    fun useDisplay(on: Boolean, name: String? = null) {
        elsewhere = on
        wanted = name
        prefs.edit().putBoolean("display", on).putString("display_name", name).apply()
        if (on) show(true)
    }

    private val active get() = if (display != null) whole else corner

    /** Tells the script what is looked at. */
    private fun publish() = send(active.tree.ui + mapOf("view" to if (display != null) "screen" else "corner", "earned" to earned))

    fun update(values: Map<String, Any?>) {
        values["_scriptError"]?.let { if (it != failed) { failed = it; System.err.println("${pack.id}: $it") } }
        // Neither a game being played nor a wait for one: the script failed or doesn't know this game, and what is there stays.
        if (values["ready"] == null) return
        warnShown = (values["warn"] as? Map<*, *>)?.get("show") == true
        val warnings = mutableListOf<String>()
        // A picture made for the other one may still be on its way after a switch.
        if ("c" in values == (display == null) || values["waiting"] == true) active.fill(values, warnings)
        if (warnShown) warning?.fill(values, warnings)
        CompanionController.logWarnings("update()", warnings)
    }

    fun apply(result: Any?) {
        val warnings = mutableListOf<String>()
        active.tree.perform(Actions.parseScriptResult(result, warnings))
        CompanionController.logWarnings("script action result", warnings)
    }

    /** Looks for the display it should be on: one that came, or went. [game]: where the game is. */
    fun follow(game: GraphicsDevice?) {
        val next = if (!elsewhere || !shown || game == null) null else displays().filter { it.id != game.iDstring }.let { free ->
            free.firstOrNull { it.id == wanted } ?: free.firstOrNull { it.id == display?.id } ?: free.lastOrNull()
        }
        if (next == display) return
        display = next
        publish()
    }

    // ---- what the player has earned already

    private val listener = object : RetroAchievements.GameListener {
        override fun onGameLoaded(title: String?, total: Int, unlocked: Int, imageUrl: String?, error: String?) = readEarned()
        override fun onEvent(type: Int, title: String?, description: String?, points: Int, badgeUrl: String?) {
            if (type == RetroAchievements.EVENT_ACHIEVEMENT) readEarned()
        }
    }
    private fun readEarned() = RetroAchievements.achievements { sets, _ ->
        earned = sets?.sets.orEmpty().flatMap { it.achievements }.filter { it.unlocked }.joinToString("\n") { it.title }
        publish()
    }

    init {
        RetroAchievements.addGameListener(listener)
        publish()
    }

    // ---- drawing

    @Composable
    private fun Show(view: View, modifier: Modifier = Modifier) {
        if (view.filled) TouchHold { CompanionScreen(view.tree, view.platform, modifier, screen = view.screen) }
    }

    /** Over the game: the guide unless it is hidden or has a display, and its warnings either way. */
    @Composable
    fun Overlay() = BoxWithConstraints(Modifier.fillMaxSize()) {
        // Sized to the picture, as the game's own hearts and text are; readable in a small window, and never most of it.
        val scale = minOf(maxOf(maxHeight.value / 1080f, 0.72f) * size / 100f, maxHeight.value * 0.8f / spec.corner.height, maxWidth.value * 0.7f / spec.corner.width)
        val edge = 16f * scale
        val high = spec.corner.height * scale
        fun across(width: Float) = edge + (maxWidth.value - 2 * edge - width) * place.across
        // An upright window has its room below the game.
        val top = edge + (maxHeight.value - 2 * edge - high) * if (maxHeight > maxWidth) 1f else place.down
        if (shown && display == null) {
            Panel(corner, scale, across(spec.corner.width * scale), top, Modifier.alpha(opacity / 100f))
        }
        if (warns && warnShown && warning != null && spec.warning != null) {
            val tall = spec.warning.height * scale
            val under = top + high + edge / 2
            // At the same spot when the guide itself is hidden or elsewhere: it is chosen to keep the game's hearts and text clear.
            val at = if (under + tall <= maxHeight.value) under else top - edge / 2 - tall
            Panel(warning, scale, across(spec.warning.width * scale), at.coerceAtLeast(0f), Modifier)
        }
    }

    @Composable
    private fun Panel(view: View, scale: Float, left: Float, top: Float, modifier: Modifier) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
            // A tap on it that nothing takes isn't one on the game, which would open the menu.
            Box(Modifier.offset((left / scale).dp, (top / scale).dp).requiredSize(view.screen.width.dp, view.screen.height.dp).then(modifier).pointerInput(Unit) { detectTapGestures { } }) { Show(view) }
        }
    }

    /** The whole of a second display. It never takes the keyboard or the controller from the game. */
    @Composable
    fun OnDisplay(title: String) {
        val on = display ?: return
        key(on) {
            val at = on.bounds
            Window({ useDisplay(false) }, remember { WindowState(position = WindowPosition(at.x.dp, at.y.dp), size = DpSize(at.width.dp, at.height.dp)) },
                title = "$title: guide", undecorated = true, resizable = false, focusable = false, alwaysOnTop = true) { Show(whole) }
        }
    }

    data class Display(val id: String, val name: String, val bounds: Rectangle)

    companion object {
        /** Every display Windows has extended the desktop to, in its order: a new one is the last. */
        fun displays(): List<Display> = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.mapIndexed { i, it ->
            val mode = it.displayMode
            Display(it.iDstring, "Display ${i + 1}, ${mode.width} x ${mode.height}", it.defaultConfiguration.bounds)
        }
    }
}
