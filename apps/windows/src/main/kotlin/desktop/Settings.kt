package desktop

import android.media.SoundFile
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.khumam.gbaduo.achievements.AchievementPopupStyle
import com.khumam.gbaduo.achievements.HardcoreMode
import com.khumam.gbaduo.achievements.PickedSound
import com.khumam.gbaduo.achievements.RetroAchievements
import com.khumam.gbaduo.achievements.SetCompleteSound
import com.khumam.gbaduo.achievements.UnlockSound
import com.khumam.gbaduo.companion.CompanionMode
import com.khumam.gbaduo.companion.CompanionSettings
import com.khumam.gbaduo.disc.Bios
import com.khumam.gbaduo.disc.PsxSettings
import com.khumam.gbaduo.disc.PsxTextures
import com.khumam.gbaduo.ds.DsBios
import com.khumam.gbaduo.ds.DsSettings
import com.khumam.gbaduo.emu.AspectRatio
import com.khumam.gbaduo.emu.AspectSettings
import com.khumam.gbaduo.emu.ColorCorrection
import com.khumam.gbaduo.emu.ColorSettings
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.NativeLibs
import com.khumam.gbaduo.emu.PerfOverlay
import com.khumam.gbaduo.emu.PerfOverlaySettings
import com.khumam.gbaduo.emu.RewindSettings
import com.khumam.gbaduo.emu.ScaleSettings
import com.khumam.gbaduo.emu.ShaderChoice
import com.khumam.gbaduo.emu.TiltShift
import com.khumam.gbaduo.emu.TiltShiftSettings
import com.khumam.gbaduo.library.RomArchive
import com.khumam.gbaduo.library.ui.AppTheme
import com.khumam.gbaduo.library.ui.Appearance
import com.khumam.gbaduo.library.ui.LibraryLayout
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.n64.N64Settings
import com.khumam.gbaduo.n64.N64Textures
import com.khumam.gbaduo.player.AutoState
import com.khumam.gbaduo.player.FastForwardSpeed
import com.khumam.gbaduo.player.GameSpeed
import com.khumam.gbaduo.player.QuickMenuItem
import com.khumam.gbaduo.player.QuickMenuItems
import com.khumam.gbaduo.psp.PspSettings
import java.awt.Desktop
import java.io.File
import java.net.URI
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/** One line of the settings: what it is, how it is now, and what a click does. [on] for the ones that are only on or off. */
class SettingRow(val title: String, val value: String, val on: Boolean? = null, val pick: () -> Unit)

class SettingSection(val title: String, val rows: List<SettingRow>, val note: String? = null)

/**
 * Every setting of the phone app that a PC has a use for, in the same groups and kept in the same places, so the code both
 * share reads them as it does there. [open] shows a page of choices, [done] takes it away again.
 */
class Settings(
    private val open: (MenuPage) -> Unit,
    private val done: () -> Unit,
    private val say: (String) -> Unit,
    private val games: () -> List<Game> = { emptyList() },
    private val gamesChanged: () -> Unit = {},
    private val openPacks: () -> Unit = {},
    private val capture: (((Int?, Int?) -> Unit)?) -> Unit = {},
    private val popups: AchievementPopups? = null,
    private val exit: () -> Unit = {},
) {
    private val context = AppFiles.context

    /** Read by whatever shows the rows, so it follows a change. */
    private var changes by mutableStateOf(0)
    private fun changed() { changes++; done() }

    private fun toggle(title: String, on: Boolean, whenOn: String, whenOff: String = "Off", set: (Boolean) -> Unit) =
        SettingRow(title, if (on) whenOn else whenOff, on) { set(!on); changed() }

    private fun <T> choice(title: String, options: List<T>, now: T, label: (T) -> String, text: String? = null, set: (T) -> Unit) =
        SettingRow(title, label(now)) { pick(title, options, now, label, text) { set(it); changed() } }

    private fun <T> pick(title: String, options: List<T>, now: T?, label: (T) -> String, text: String? = null, back: () -> Unit = done, picked: (T) -> Unit) =
        open(MenuPage(title, options.map { (if (it == now) "▶ " else "") + label(it) to { picked(it) } }, options.indexOf(now), back, text))

    private fun run(action: () -> Unit) { runCatching(action).onFailure { say(it.message ?: "That didn't work.") } }

    fun sections(): List<SettingSection> {
        changes
        return listOf(games_(), look(), picture(), consoles(), saves(), controls(), companion(), achievements(), about())
    }

    // ---- games

    private fun games_() = SettingSection("Games", listOf(
        SettingRow("Game folders", Library.folders.size.let { if (it == 0) "None yet" else "$it added" }, pick = ::folders),
        SettingRow("Find missing covers", Covers.count().let { if (it == 0) "Downloads box art by each game's name" else "$it games have one" }, pick = ::findCovers),
        SettingRow("Covers from a folder", "Uses pictures named like your games") {
            chooseFolder("Choose a folder of cover pictures") { folder ->
                say("Looking through the pictures…")
                background({ Covers.fromFolder(folder, games()) }) { say("$it covers added"); changed() }
            }
        },
        SettingRow("SteamGridDB key", if (Covers.steamGridDbKey == null) "None. Finds covers Libretro doesn't have" else "Added", pick = ::steamGridDb),
        SettingRow("Companion packs", "${AppFiles.packs.list().size} installed", pick = openPacks),
    ))

    private fun folders(): Unit = open(MenuPage("Game folders", listOf("Add a folder" to { addFolder(::folders) }) +
        Library.folders.map { folder -> "Remove ${folder.path}" to { Library.folders -= folder; gamesChanged(); changes++; folders() } } + ("Done" to ::changed),
        0, ::changed, "Removing a folder only takes it off the list. The files stay."))

    fun addFolder(then: () -> Unit = {}) = chooseFolder("Choose a game folder") { Library.folders += it; gamesChanged(); changes++; then() }

    private fun findCovers() {
        val missing = games().filter { !Covers.has(it) }
        if (missing.isEmpty()) return say("Every game has a cover already.")
        var stopped = false
        fun progress(at: Int, found: Int) = open(MenuPage("Finding covers", listOf("Stop" to { stopped = true; changed() }), back = { stopped = true; changed() },
            text = "$at of ${missing.size}, $found found. Pictures you already have are kept."))
        progress(0, 0)
        thread(isDaemon = true) {
            var found = 0
            var problem: String? = null
            for ((i, game) in missing.withIndex()) {
                if (stopped) break
                SwingUtilities.invokeLater { if (!stopped) progress(i, found) }
                runCatching { if (Covers.find(game)) found++ }.onFailure { problem = it.message }
            }
            SwingUtilities.invokeLater {
                say(if (found == 0 && problem != null) problem!! else "$found covers found" + (problem?.let { ". $it" } ?: "") + if (found < missing.size && !stopped) ". Right-click a game to pick its picture yourself." else "")
                if (!stopped) changed()
            }
        }
    }

    private fun steamGridDb() {
        val field = MenuField("Key", secret = true)
        open(MenuPage("SteamGridDB key", listOfNotNull(
            "Save" to { if (field.value.isNotBlank()) { Covers.steamGridDbKey = field.value; if (Covers.steamGridDbKey == null) say("The key couldn't be kept safely, so it wasn't saved.") else background(Covers::checkKey, say) }; changed() },
            ("Remove the key" to { Covers.steamGridDbKey = null; changed() }).takeIf { Covers.steamGridDbKey != null },
            "Get a free key from their website" to { browse("https://www.steamgriddb.com/profile/preferences/api") },
        ), back = done, fields = listOf(field), text = "Only game titles are sent. The key is kept encrypted on this PC."))
    }

    // ---- look

    private fun look() = SettingSection("Look", listOf(
        choice("Theme", AppTheme.ALL, Look.theme, { it.name }) { Appearance.setTheme(context, it) },
        toggle("Graph paper background", !Pixel.plainBackground, "On", "Off: plain") { Appearance.setPlainBackground(context, !it) },
        choice("Library layout", LibraryLayout.entries, Appearance.layout(context), { it.label }) { Appearance.setLayout(context, it) },
        toggle("Open the app in full screen", KeptWindow.libraryFullscreen, "On") { KeptWindow.libraryFullscreen = it },
        toggle("Start games in full screen", KeptWindow.gamesFullscreen, "On") { KeptWindow.gamesFullscreen = it },
    ), "F11 or Alt+Enter goes in and out of full screen anywhere. In a game, Esc opens the menu, with Exit at the end.")

    // ---- picture

    /** Also a page of the menu in a game. */
    fun pictureRows() = listOfNotNull(
        if (!AutoHdr.available) null else toggle("Auto HDR", AutoHdr.on, if (AutoHdr.allowed) "On: on an HDR screen, Windows shows it as it shows RetroArch" else "On, but Auto HDR is off in Windows' own display settings", "Off: plain colors at Windows' SDR brightness") {
            AutoHdr.set(it); say("Auto HDR is ${if (it) "on" else "off"} from the next start.")
        },
        choice("Color correction", ColorCorrection.entries, ColorSettings.default(context), { it.displayName }, "Makes colors look as they did on the console's own screen.") { ColorSettings.setDefault(context, it) },
        choice("Aspect ratio", AspectRatio.entries, AspectSettings.default(context), { it.displayName }) { AspectSettings.setDefault(context, it) },
        toggle("Integer scaling", ScaleSettings.integer(context), "On: exact whole pixels, with bars", "Off: as big as fits") { ScaleSettings.setInteger(context, it) },
        toggle("Skip repeated pictures", RepeatSettings.skip(context), "On: a 20 fps game shows 20 pictures a second. Best with Lossless Scaling", "Off: always one for every frame, about 60 a second") { RepeatSettings.set(context, it) },
        choice("Tilt-shift blur", TiltShift.entries, TiltShiftSettings.default(context), { it.displayName }, "Blurs the top and bottom of the picture, like a photo of a model.") { TiltShiftSettings.setDefault(context, it) },
        choice("Performance overlay", PerfOverlay.entries, PerfOverlaySettings.default(context), { it.displayName }) { PerfOverlaySettings.setDefault(context, it) },
    )

    private fun picture() = SettingSection("Picture", listOf(SettingRow("Shaders", Console.entries.filter { Shaders.of(it) != ShaderChoice.OFF }
        .joinToString { "${it.label}: ${Shaders.of(it).displayName}" }.ifEmpty { "Off" }, pick = ::shaders)) + pictureRows(),
        "Frame smoothing isn't here: Lossless Scaling does that on a PC.")

    private fun shaders(): Unit = pick("Shaders", Console.entries, null, { "${it.label}: ${Shaders.of(it).displayName}" }, "Each console keeps its own.") { console ->
        ShaderMenu(console, { open(it ?: return@ShaderMenu done()) }, { changes++; shaders() }, say) { }.show()
    }

    // ---- consoles

    private fun consoles() = SettingSection("Consoles", listOf(
        SettingRow("DS picture", DsSettings.summary(context)) { DsSettings.showMenu(context, ::changed) },
        SettingRow("DS BIOS and firmware", DsBios.Part.entries.count { DsBios.file(context, it) != null }.let { if (it == 0) "Built-in" else "$it of 3 added" }, pick = ::dsBios),
        SettingRow("PS1 picture (SwanStation)", PsxSettings.current(context, PsxSettings.SWANSTATION.first()).label) { psx("PS1 picture (SwanStation)", PsxSettings.SWANSTATION) },
        SettingRow("PS1 picture and speed (PCSX)", PsxSettings.current(context, PsxSettings.ALL.first()).label) { psx("PS1 picture and speed (PCSX)", PsxSettings.ALL) },
        SettingRow("PS1 BIOS", Bios.list(context).size.let { if (it == 0) "Built-in" else "$it added" }, pick = ::bios),
        SettingRow("PS1 texture packs", PsxTextures.installed(context).size.let { if (it == 0) "None" else "$it added" }, pick = ::psxTextures),
        SettingRow("N64 graphics", N64Settings.summary(context)) { N64Settings.showMenu(context, ::changed) },
        SettingRow("N64 texture packs", N64Textures.installed(context).size.let { if (it == 0) "None" else "$it added" }, pick = ::n64Textures),
        SettingRow("PSP picture and performance", PspSettings.summary(context)) { PspSettings.showMenu(context, ::changed) },
    ), "Changes apply the next time a game starts. PS1 games run on SwanStation unless a game's own menu says otherwise.")

    private fun psx(title: String, settings: List<PsxSettings.Setting>, row: Int = 0): Unit = open(MenuPage(title, settings.mapIndexed { i, setting ->
        val now = PsxSettings.current(context, setting)
        "${setting.title}: ${now.label}" to { pick(setting.title, setting.choices, now, { it.label }, back = { psx(title, settings, i) }) { PsxSettings.set(context, setting, it); psx(title, settings, i) } }
    } + listOf("Back to defaults" to { PsxSettings.reset(context, settings); psx(title, settings) }, "Done" to ::changed), row, ::changed))

    private fun bios() {
        val files = Bios.list(context)
        open(MenuPage("PlayStation BIOS", listOf("Add a BIOS file" to { pickFile("Choose a PlayStation BIOS") { file -> run { Bios.import(context, Uri(file)) }; bios() } }) +
            files.map { "Remove ${it.name}" to { Bios.remove(it); bios() } } + listOf(
                "Use the built-in one anyway: ${if (Bios.useHle(context)) "on" else "off"}" to { Bios.setUseHle(context, !Bios.useHle(context)); bios() },
                "PlayStation logo at the start: ${if (Bios.showBootLogo(context)) "on" else "off"}" to { Bios.setShowBootLogo(context, !Bios.showBootLogo(context)); bios() },
                "Done" to ::changed), 0, ::changed,
            "Games start without one. A real BIOS from your own console is a little more accurate."))
    }

    private fun dsBios(): Unit = open(MenuPage("DS BIOS and firmware", listOf(
        "Add a file" to { pickFile("Choose bios7.bin, bios9.bin or firmware.bin") { file -> run { say("${DsBios.import(context, Uri(file)).label} added") }; dsBios() } }) +
        DsBios.Part.entries.filter { DsBios.file(context, it) != null }.map { "Remove ${it.label}" to { DsBios.remove(context, it); dsBios() } } + listOf(
            "Use the built-in ones anyway: ${if (DsBios.useFree(context)) "on" else "off"}" to { DsBios.setUseFree(context, !DsBios.useFree(context)); dsBios() },
            "Done" to ::changed), 0, ::changed, "Games start without them."))

    private fun psxTextures(): Unit = textures("PS1 texture packs", Console.PSX, PsxTextures.installed(context).map { it.serial to { PsxTextures.remove(it) } },
        "HD textures need the SwanStation emulator, which games with a pack use by themselves.", ::psxTextures) { game, file ->
        if (file.isDirectory) PsxTextures.importFolder(context, Uri(file), game.gameCode) {} else PsxTextures.importFile(context, Uri(file), file.name, game.gameCode) {}
    }

    private fun n64Textures(): Unit = textures("N64 texture packs", Console.N64, N64Textures.installed(context).map { it.name to { N64Textures.remove(it) } },
        "Packs need the GLideN64 renderer, in N64 graphics.", ::n64Textures) { game, file ->
        val name = N64Textures.internalName(game.file.inputStream().buffered().use { RomArchive.readRom(game.file.name, it) }!!.bytes.copyOf(0x40))
        if (file.isDirectory) N64Textures.importFolder(context, Uri(file), name) {} else N64Textures.importFile(context, Uri(file), file.name, name) {}
    }

    private fun textures(title: String, console: Console, installed: List<Pair<String, () -> Unit>>, text: String, again: () -> Unit, install: (Game, File) -> Int) =
        open(MenuPage(title, listOf("Add a pack" to {
            val mine = games().filter { it.platform.console == console }
            if (mine.isEmpty()) say("Add your ${console.label} games first: a pack belongs to a game.")
            else pick("Which game is it for?", mine, null, { it.title }, back = again) { game -> again(); pickTexturePack(game.title) { file -> install(game, file) } }
        }) + installed.map { (name, remove) -> "Remove $name" to { remove(); again() } } + ("Done" to ::changed), 0, ::changed, text))

    // ---- saves

    private fun saves(): SettingSection {
        val rewind = RewindSettings.load(context)
        fun set(next: RewindSettings) = RewindSettings.save(context, next)
        return SettingSection("Saves and rewind", listOf(
            SettingRow("Save folder", AppFiles.saves.path, pick = ::saveFolder),
            toggle("Auto save", AutoState.save(context), "On: leaving a game saves its state") { AutoState.setSave(context, it) },
            toggle("Auto load", AutoState.load(context), "On: a game goes on where you left it") { AutoState.setLoad(context, it) },
            toggle("Rewind", rewind.enabled, "On") { set(rewind.copy(enabled = it)) },
            choice("Rewind style", listOf(true, false), rewind.screen, { if (it) "Pictures: pause and pick a moment" else "Hold: the game runs backwards" }) { set(rewind.copy(screen = it)) },
            choice("Rewind memory", RewindSettings.BUFFER_SIZES, rewind.bufferMb, { "$it MB" }, "More goes further back.") { set(rewind.copy(bufferMb = it)) },
            choice("Rewind steps", RewindSettings.GRANULARITIES, rewind.granularity, { if (it == 1) "Every frame" else "Every $it frames" }, "For the Hold style: bigger steps go further back and faster.") { set(rewind.copy(granularity = it)) },
        ), "Rewind changes apply the next time a game starts.")
    }

    private fun saveFolder(): Unit = open(MenuPage("Save folder", listOf(
        "Open it" to { run { AppFiles.saves.mkdirs(); Desktop.getDesktop().open(AppFiles.saves) } },
        "Move it" to { moveSaves() }, "Done" to ::changed), 0, ::changed,
        "${AppFiles.saves.path}\n\nIn a synced folder such as OneDrive your saves follow you to another PC. Close your games before you move it."))

    private fun moveSaves() = chooseFolder("Choose where the saves go", ::moveSaves)

    private fun moveSaves(chosen: File) {
        val from = AppFiles.saves
        val to = if (chosen.name == "Vintage Duo Plus saves") chosen else File(chosen, "Vintage Duo Plus saves")
        if (to.absoluteFile.startsWith(from.absoluteFile)) return say("Pick a folder outside the one the saves are in now.")
        say("Copying your saves…")
        background({
            to.mkdirs()
            // A save that is already there and newer stays.
            from.walkTopDown().filter { it.isFile }.forEach { file ->
                val target = File(to, file.relativeTo(from).path)
                if (target.lastModified() < file.lastModified()) { target.parentFile.mkdirs(); file.copyTo(target, overwrite = true); target.setLastModified(file.lastModified()) }
            }
        }) { AppFiles.saves = to; say("Saves are in $to now. The old folder is still there as a copy."); changed() }
    }

    // ---- controls

    private fun controls() = SettingSection("Controls", listOf(
        SettingRow("Controller and hotkeys", Pad.device?.let { "Connected: ${Pads.name(it.id)}" } ?: "Buttons and hotkeys, for all consoles or each one") {
            ControlsMenu(null, open, ::changed, capture).show()
        },
        SettingRow("Quick menu", "${QuickMenuItems.hidden(context).size.let { if (it == 0) "Shows everything" else "$it rows hidden" }}") { quickMenu() },
        choice("Game speed", GameSpeed.SPEEDS, GameSpeed.get(context), GameSpeed::label) { GameSpeed.set(context, it) },
        choice("Fast-forward speed", FastForwardSpeed.SPEEDS, FastForwardSpeed.get(context), { "${it}x" }) { FastForwardSpeed.set(context, it) },
    ))

    private fun quickMenu(row: Int = 0) {
        val items = QuickMenuItem.entries - QuickMenuItem.SMOOTHING
        open(MenuPage("Quick menu", items.mapIndexed { i, item ->
            val shown = QuickMenuItems.shown(context, item)
            "${if (shown) "Shown" else "Hidden"}: ${item.label}" to { QuickMenuItems.setShown(context, item, !shown); quickMenu(i) }
        } + listOf("Show everything" to { QuickMenuItems.reset(context); quickMenu() }, "Done" to ::changed), row, ::changed, "What the menu in a game shows."))
    }

    // ---- companion

    private fun companion(): SettingSection {
        val prefs = context.getSharedPreferences("player", android.content.Context.MODE_PRIVATE)
        val place = CompanionPlace.entries.firstOrNull { it.name == prefs.getString("companion_place", null) } ?: CompanionPlace.AUTO
        return SettingSection("Companion", listOf(
            SettingRow("Companion packs", "${AppFiles.packs.list().size} installed", pick = openPacks),
            choice("Companion screen", CompanionMode.entries.reversed(), CompanionSettings.mode(context), {
                when (it) { CompanionMode.ACTIVE -> "The pack's screen"; CompanionMode.BLANK_ART -> "Black, with the game's cover"; CompanionMode.OFF -> "Off until you ask for it" }
            }) { CompanionSettings.setMode(context, it) },
            choice("Where it goes", CompanionPlace.entries, place, { it.label }) { prefs.edit().putString("companion_place", it.name).apply() },
            toggle("Packs can change games", CompanionSettings.allowWrites(context), "On: each pack asks first, per game", "Off: packs only read the game") { CompanionSettings.setAllowWrites(context, it) },
        ))
    }

    // ---- RetroAchievements

    // Signing in needs one of the consoles' libraries; games run in programs of their own.
    private val raReady by lazy { runCatching { NativeLibs.load(Console.NES); RetroAchievements.init(context) }.isSuccess }

    private fun achievements(): SettingSection {
        val user = if (raReady) RetroAchievements.storedUsername else null
        return SettingSection("RetroAchievements", listOfNotNull(
            SettingRow("Account", user?.let { "Signed in as $it" } ?: "Sign in") { if (user == null) signIn() else signedIn(user) }.takeIf { raReady },
            toggle("Hardcore mode", HardcoreMode.enabled(context), "On: no save states, rewind, cheats or pack changes") { HardcoreMode.setEnabled(context, it) },
        ) + sound("Unlock sound", UnlockSound) + sound("Set complete sound", SetCompleteSound) + listOf(
            choice("Popup size", AchievementPopupStyle.Size.entries, AchievementPopupStyle.size(context), { it.displayName }) { AchievementPopupStyle.setSize(context, it) },
            choice("Popup opacity", AchievementPopupStyle.OPACITIES, AchievementPopupStyle.opacity(context), { "$it%" }) { AchievementPopupStyle.setOpacity(context, it) },
            SettingRow("Show a sample popup", "With its sound") { popups?.sample() },
            SettingRow("Show the set complete popup", "The big one, for every achievement in a set") { popups?.sampleSet() },
        ))
    }

    private fun sound(title: String, sound: PickedSound): SettingRow {
        val name = if (sound.enabled(context)) "${sound.customName(context) ?: "Built-in"}, ${sound.volume(context)}%" else "Off"
        return SettingRow(title, name) { soundPage(title, sound) }
    }

    private fun soundPage(title: String, sound: PickedSound): Unit = open(MenuPage(title, listOfNotNull(
        "Sound: ${if (sound.enabled(context)) "on" else "off"}" to { sound.setEnabled(context, !sound.enabled(context)); soundPage(title, sound) },
        "Volume: ${sound.volume(context)}%" to { pick("Volume", sound.VOLUMES, sound.volume(context), { "$it%" }, back = { soundPage(title, sound) }) { sound.setVolume(context, it); sound.play(context); soundPage(title, sound) } },
        "Use a file of your own (.mp3 or .wav)" to { pickFile("Choose an .mp3 or .wav sound") { file ->
            if (SoundFile.plays(file)) { sound.setCustom(context, Uri(file), file.name); sound.play(context) }
            else say("That file can't be played here. Pick an .mp3 or a .wav.")
            soundPage(title, sound)
        } },
        ("Back to the built-in sound" to { sound.setCustom(context, null, null); soundPage(title, sound) }).takeIf { sound.customUri(context) != null },
        "Play it" to { sound.play(context) }, "Done" to ::changed), 0, ::changed))

    private fun signIn() = open(signInPage({ open(it ?: return@signInPage done()) }, ::changed, ::changed))

    private fun signedIn(user: String) = open(MenuPage("RetroAchievements", listOf(
        "Sign out" to { RetroAchievements.logout(); changed() }, "Back" to done), 1, done, "Signed in as $user."))

    // ---- about

    private fun about() = SettingSection("About", listOf(
        SettingRow("Vintage Duo Plus", System.getProperty("jpackage.app-version")?.let { "Version $it for Windows" } ?: "For Windows") {
            open(MenuPage("Vintage Duo Plus", listOf("Close" to done), 0, done, "Fan-made, not affiliated with Nintendo or Sony. Use your own legally dumped games and BIOS files."))
        },
        SettingRow("Check for updates", Updates.installed?.let { "You have $it" } ?: "Only for the built program", pick = ::checkForUpdates),
        toggle("Look for updates by itself", Updates.atStart, "When the app opens, and says so at the bottom") { Updates.atStart = it },
        SettingRow("All downloads", "Opens the releases page") { browse("$SOURCE/releases") },
        SettingRow("Source on GitHub", SOURCE.removePrefix("https://")) { browse(SOURCE) },
        SettingRow("Credits", "Who made what this is built on") { open(MenuPage("Credits", listOf("Support khumam on Ko-fi" to { browse("https://ko-fi.com/khumam") }, "Close" to done), 1, done,
            "Based on GBA Duo by khumam and the GBA Duo Plus fork by levi-soft. Games run on mGBA (GBA, GBC, GB), Snes9x (SNES), FCEUmm (NES), melonDS (DS), " +
                "SwanStation and PCSX ReARMed (PS1), Mupen64Plus-Next (N64) and PPSSPP (PSP). Controllers work by SDL. Covers come from Libretro and SteamGridDB.")) },
    ))

    private fun checkForUpdates() {
        if (Updates.installed == null) return browse("$SOURCE/releases")
        var left = false
        val close = { left = true; done() }
        open(MenuPage("Updates", listOf("Cancel" to close), 0, close, "Looking for a newer version…"))
        thread(isDaemon = true) {
            val found = runCatching(Updates::check)
            SwingUtilities.invokeLater {
                if (!left) found.onSuccess { if (it == null) updatePage("You have the newest version, ${Updates.installed}.") else offer(it) }
                    .onFailure { updatePage("Couldn't look for updates. ${it.message ?: "Check your connection."}", "Try again" to ::checkForUpdates) }
            }
        }
    }

    private fun updatePage(text: String, vararg rows: Pair<String, () -> Unit>) = open(MenuPage("Updates", rows.toList() + ("Close" to done), 0, done, text))

    private fun offer(release: Updates.Release): Unit = updatePage(
        "Version ${release.version} is out. You have ${Updates.installed}. The app closes to update and opens again by itself. Your games, saves and settings stay.",
        "Download and install (${release.size / 1_000_000} MB)" to { download(release) }, "What's new" to { browse("$SOURCE/commits/main/apps/windows") })

    private fun download(release: Updates.Release) {
        if (Updates.inUse()) return updatePage("Close your game and any other window of the app first.", "Try again" to { download(release) })
        var stopped = false
        val stop = { stopped = true; done() }
        val page = { text: String -> open(MenuPage("Updates", listOf("Stop" to stop), 0, stop, text)) }
        page("Downloading version ${release.version}…")
        thread(isDaemon = true) {
            var shown = 0
            val result = runCatching {
                val file = Updates.download(release) { done ->
                    val percent = (done * 100).toInt()
                    if (percent != shown) { shown = percent; SwingUtilities.invokeLater { if (!stopped) page("Downloading version ${release.version}: $percent%") } }
                    !stopped
                } ?: return@thread
                if (Updates.inUse()) throw IllegalStateException("Close your game first, then try again.")
                if (stopped) return@thread
                Updates.install(release, file)
            }
            SwingUtilities.invokeLater { result.onSuccess { exit() }.onFailure { if (!stopped) updatePage(it.message ?: "That didn't work.", "Try again" to { download(release) }) } }
        }
    }

    private fun browse(address: String) = run { Desktop.getDesktop().browse(URI(address)) }

    private fun <T> background(work: () -> T, then: (T) -> Unit) {
        thread(isDaemon = true) {
            val result = runCatching(work)
            SwingUtilities.invokeLater { result.onSuccess(then).onFailure { say(it.message ?: "That didn't work.") } }
        }
    }

    private companion object { const val SOURCE = "https://github.com/Testing-Apps477/vintage-duo-plus" }
}
