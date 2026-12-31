package com.khumam.gbaduo.settings

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import com.khumam.gbaduo.R
import com.khumam.gbaduo.achievements.HardcoreMode
import com.khumam.gbaduo.achievements.RetroAchievements
import com.khumam.gbaduo.companion.CompanionMode
import com.khumam.gbaduo.companion.CompanionSettings
import com.khumam.gbaduo.debug.StudioConnectionSettings
import com.khumam.gbaduo.emu.AspectRatio
import com.khumam.gbaduo.emu.AspectSettings
import com.khumam.gbaduo.emu.ColorCorrection
import com.khumam.gbaduo.emu.ColorSettings
import com.khumam.gbaduo.emu.PerfOverlay
import com.khumam.gbaduo.emu.PerfOverlaySettings
import com.khumam.gbaduo.emu.RewindSettings
import com.khumam.gbaduo.emu.TiltShift
import com.khumam.gbaduo.emu.TiltShiftSettings
import com.khumam.gbaduo.emu.SmoothingSettings
import com.khumam.gbaduo.emu.ScaleSettings
import com.khumam.gbaduo.emu.ShaderChoice
import com.khumam.gbaduo.emu.ShaderPreset
import com.khumam.gbaduo.emu.ShaderSettings
import com.khumam.gbaduo.library.RomLibrary
import com.khumam.gbaduo.player.AutoState
import com.khumam.gbaduo.player.PixelMenuDialog
import com.khumam.gbaduo.library.artwork.Artwork
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.storage.SaveFolder

/** The settings menu: ROM folders, save folder, pack writes, RetroAchievements and About, as pixel cards. */
class SettingsActivity : PixelPage() {

    private lateinit var foldersSummary: TextView
    private lateinit var raSummary: TextView
    private lateinit var savesSummary: TextView
    private lateinit var writesSummary: TextView
    private lateinit var autoSaveSummary: TextView
    private lateinit var autoLoadSummary: TextView
    private lateinit var rewindSummary: TextView
    private lateinit var rewindStyleSummary: TextView
    private lateinit var rewindBufferSummary: TextView
    private lateinit var rewindGranularitySummary: TextView
    private lateinit var scrapingSummary: TextView
    private lateinit var shaderSummary: TextView
    private lateinit var colorSummary: TextView
    private lateinit var aspectSummary: TextView
    private lateinit var tiltSummary: TextView
    private lateinit var smoothingSummary: TextView
    private lateinit var scaleSummary: TextView
    private lateinit var perfSummary: TextView
    private lateinit var studioSummary: TextView
    private lateinit var companionSummary: TextView
    private lateinit var dsPerformanceSummary: TextView
    private lateinit var psxPerformanceSummary: TextView
    private lateinit var n64Summary: TextView
    private lateinit var pspSummary: TextView
    private lateinit var ffSpeedSummary: TextView
    private lateinit var gameSpeedSummary: TextView

    private val raListener: (RetroAchievements.State) -> Unit = { state ->
        raSummary.text = when (state) {
            is RetroAchievements.State.LoggedIn -> getString(R.string.ra_logged_in_as, state.displayName, state.score)
            RetroAchievements.State.LoggingIn -> getString(R.string.ra_logging_in)
            else -> getString(R.string.ra_logged_out)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RetroAchievements.init(this)
        page(getString(R.string.settings_title))

        // Games: where they come from and how they look on the shelf.
        group(R.string.settings_group_games, first = true)
        val (folders, foldersText) = menuCard(R.drawable.ic_folders, Pixel.YELLOW,
            getString(R.string.manage_folders), getString(R.string.rom_folders_summary)) {
            startActivity(Intent(this, RomFoldersActivity::class.java))
        }
        foldersSummary = foldersText
        menuCard(R.drawable.ic_settings, Pixel.MINT, getString(R.string.appearance_title), getString(R.string.appearance_summary)) {
            startActivity(Intent(this, AppearanceActivity::class.java))
        }
        scrapingSummary = menuCard(R.drawable.ic_settings, Pixel.PINK,
            getString(R.string.scraping_title), getString(R.string.scraping_summary)) {
            startActivity(Intent(this, ScrapingActivity::class.java))
        }.second

        // Nintendo DS: the player's own BIOS (optional), and picture and performance both ways.
        group(R.string.settings_group_ds)
        menuCard(R.drawable.ic_folders, Pixel.CORAL, getString(R.string.ds_bios_title), getString(R.string.ds_bios_summary)) {
            startActivity(Intent(this, DsBiosActivity::class.java))
        }
        dsPerformanceSummary = menuCard(R.drawable.ic_settings, Pixel.MINT, getString(R.string.ds_performance_title), "") {
            startActivity(Intent(this, DsPerformanceActivity::class.java))
        }.second

        // PlayStation: the player's own BIOS, and performance both ways.
        group(R.string.settings_group_playstation)
        menuCard(R.drawable.ic_folders, Pixel.CORAL, getString(R.string.psx_bios_title), getString(R.string.psx_bios_summary)) {
            startActivity(Intent(this, PsxBiosActivity::class.java))
        }
        psxPerformanceSummary = menuCard(R.drawable.ic_settings, Pixel.MINT, getString(R.string.psx_performance_title), "") {
            startActivity(Intent(this, PsxPerformanceActivity::class.java))
        }.second
        menuCard(R.drawable.ic_folders, Pixel.YELLOW, "PS1 texture packs",
            "HD textures for PS1 games (PNG folders or .zip, DuckStation packs too). They run on SwanStation.") {
            startActivity(Intent(this, PsxTexturesActivity::class.java))
        }

        // Nintendo 64: the renderer and its picture settings, and texture packs.
        group(R.string.settings_group_n64)
        n64Summary = menuCard(R.drawable.ic_settings, Pixel.MINT, "N64 graphics and controls", "") {
            startActivity(Intent(this, com.khumam.gbaduo.settings.N64PerformanceActivity::class.java))
        }.second
        menuCard(R.drawable.ic_folders, Pixel.CORAL, "N64 texture packs",
            "Custom textures for N64 games (PNG folders, .hts, .htc or .zip). They need Renderer: GLideN64.") {
            startActivity(Intent(this, N64TexturesActivity::class.java))
        }

        // PSP: the picture, speed and the PSP's own settings.
        group(R.string.settings_group_psp)
        pspSummary = menuCard(R.drawable.ic_settings, Pixel.MINT, "PSP picture and performance", "") {
            startActivity(Intent(this, PspPerformanceActivity::class.java))
        }.second

        group(R.string.settings_group_saves)
        savesSummary = menuCard(R.drawable.ic_save, Pixel.CORAL,
            getString(R.string.save_folder_title), getString(R.string.save_folder_summary_none)) {
            startActivity(Intent(this, SaveFolderActivity::class.java))
        }.second
        menuCard(R.drawable.ic_save, Pixel.YELLOW, "Transfer saves",
            "Copy a game's saves and save states straight to or from your PC or another device") {
            startActivity(com.khumam.gbaduo.transfer.TransferActivity.intent(this))
        }
        autoSaveSummary = menuCard(R.drawable.ic_save, Pixel.MINT,
            getString(R.string.auto_save_title), getString(R.string.auto_save_off)) { chooseAutoSave() }.second
        autoLoadSummary = menuCard(R.drawable.ic_save, Pixel.YELLOW,
            getString(R.string.auto_load_title), getString(R.string.auto_load_off)) { chooseAutoLoad() }.second
        rewindSummary = menuCard(R.drawable.ic_save, Pixel.PINK,
            getString(R.string.rewind_title), getString(R.string.rewind_off)) { chooseRewind() }.second
        rewindStyleSummary = menuCard(R.drawable.ic_save, Pixel.YELLOW,
            getString(R.string.rewind_style_title), "") { chooseRewindStyle() }.second
        rewindBufferSummary = menuCard(R.drawable.ic_save, Pixel.PURPLE_LIGHT,
            getString(R.string.rewind_buffer_title), "") { chooseRewindBuffer() }.second
        rewindGranularitySummary = menuCard(R.drawable.ic_save, Pixel.MINT,
            getString(R.string.rewind_granularity_title), "") { chooseRewindGranularity() }.second
        note(getString(R.string.rewind_note), top = 8)

        group(R.string.settings_group_controls)
        menuCard(R.drawable.ic_settings, Pixel.MINT,
            getString(R.string.controls_title), getString(R.string.controls_summary)) {
            startActivity(Intent(this, ControllerActivity::class.java))
        }
        menuCard(R.drawable.ic_settings, Pixel.PINK,
            getString(R.string.quick_menu_settings_title), getString(R.string.quick_menu_settings_summary)) {
            startActivity(Intent(this, QuickMenuSettingsActivity::class.java))
        }
        gameSpeedSummary = menuCard(R.drawable.ic_settings, Pixel.CORAL, getString(R.string.game_speed_title),
            com.khumam.gbaduo.player.GameSpeed.label(com.khumam.gbaduo.player.GameSpeed.get(this))) { chooseGameSpeed() }.second
        ffSpeedSummary = menuCard(R.drawable.ic_settings, Pixel.YELLOW, getString(R.string.ff_speed_title),
            getString(R.string.ff_speed_value, com.khumam.gbaduo.player.FastForwardSpeed.get(this))) { chooseFfSpeed() }.second

        group(R.string.settings_group_picture)
        shaderSummary = menuCard(R.drawable.ic_settings, Pixel.YELLOW,
            getString(R.string.shader_title), getString(R.string.shader_summary)) { chooseShader() }.second
        colorSummary = menuCard(R.drawable.ic_settings, Pixel.MINT,
            getString(R.string.color_title), getString(R.string.color_summary)) { chooseColor() }.second
        aspectSummary = menuCard(R.drawable.ic_settings, Pixel.CORAL,
            getString(R.string.aspect_title), getString(R.string.aspect_summary)) { chooseAspect() }.second
        tiltSummary = menuCard(R.drawable.ic_settings, Pixel.YELLOW,
            getString(R.string.tilt_title), getString(R.string.tilt_summary)) { chooseTilt() }.second
        smoothingSummary = menuCard(R.drawable.ic_settings, Pixel.MINT,
            "Frame smoothing", "") { chooseSmoothing() }.second
        scaleSummary = menuCard(R.drawable.ic_settings, Pixel.PURPLE_LIGHT,
            getString(R.string.scale_title), getString(R.string.scale_off)) { chooseScale() }.second
        perfSummary = menuCard(R.drawable.ic_settings, Pixel.MINT,
            getString(R.string.perf_title), getString(R.string.perf_summary)) { choosePerf() }.second
        studioSummary = menuCard(R.drawable.ic_settings, Pixel.PURPLE_LIGHT,
            getString(R.string.studio_connection_title), getString(R.string.studio_connection_summary_off)) { chooseStudioConnection() }.second

        group(R.string.settings_group_companion)
        companionSummary = menuCard(R.drawable.ic_settings, Pixel.PURPLE_LIGHT,
            getString(R.string.companion_title), getString(R.string.companion_summary)) { chooseCompanion() }.second
        writesSummary = menuCard(R.drawable.ic_settings, Pixel.PURPLE_LIGHT,
            getString(R.string.pack_writes_title), getString(R.string.pack_writes_off)) { chooseWrites() }.second

        group(R.string.settings_group_more)
        raSummary = menuCard(R.drawable.ic_trophy, Pixel.MINT,
            getString(R.string.ra_title), getString(R.string.ra_logged_out)) {
            startActivity(Intent(this, RetroAchievementsActivity::class.java))
        }.second
        menuCard(R.drawable.ic_info, Pixel.PINK, getString(R.string.about_title), getString(R.string.about_tagline)) {
            startActivity(Intent(this, AboutActivity::class.java))
        }
        focusFirst(folders)
    }

    override fun onStart() {
        super.onStart()
        dsPerformanceSummary.text = com.khumam.gbaduo.ds.DsSettings.summary(this)
        psxPerformanceSummary.text = com.khumam.gbaduo.disc.PsxSettings.summary(this)
        pspSummary.text = com.khumam.gbaduo.psp.PspSettings.summary(this)
        n64Summary.text = com.khumam.gbaduo.n64.N64Settings.summary(this)
        RetroAchievements.addStateListener(raListener)
        val count = RomLibrary(this).folders.size
        foldersSummary.text = if (count == 0) getString(R.string.no_folders_yet) else getString(R.string.rom_folders_summary)
        renderWrites()
        renderAutoState()
        renderRewind()
        shaderSummary.text = getString(R.string.shader_summary_current, ShaderSettings.default(this).displayName)
        colorSummary.text = getString(R.string.shader_summary_current, ColorSettings.default(this).displayName)
        aspectSummary.text = getString(R.string.shader_summary_current, AspectSettings.default(this).displayName)
        tiltSummary.text = getString(R.string.shader_summary_current, TiltShiftSettings.default(this).displayName)
        renderSmoothing()
        perfSummary.text = getString(R.string.shader_summary_current, PerfOverlaySettings.default(this).displayName)
        renderScale()
        renderStudioConnection()
        companionSummary.text = getString(companionTitle(CompanionSettings.mode(this)))
        val artCount = Artwork.store(this).count()
        scrapingSummary.text = if (artCount == 0) getString(R.string.scraping_summary)
        else resources.getQuantityString(R.plurals.scraping_summary_count, artCount, artCount)
        val saveFolder = if (SaveFolder.uri(this) != null) SaveFolder.displayName(this) ?: getString(R.string.save_folder_unreachable) else null
        savesSummary.text = saveFolder?.let { getString(R.string.save_folder_summary_set, it) } ?: getString(R.string.save_folder_summary_none)
    }

    /** The app-wide shader (the Shader page); a game can still pick its own in Game settings. */
    private fun chooseShader() {
        startActivity(Intent(this, ShaderActivity::class.java))
    }

    /** A section heading above the cards that follow it. */
    private fun group(title: Int, first: Boolean = false) {
        content.addView(label(getString(title)), spaced(if (first) 0 else 24))
    }

    /**
     * The settings picker: the in-game menu's panel, the current choice ticked and under the cursor.
     * Picking saves it; B or Back leaves it as it was.
     */
    private fun <T> pick(title: Int, options: List<T>, current: T, name: (T) -> String, onPick: (T) -> Unit) {
        val rows = options.map { option ->
            val label = name(option)
            (if (option == current) getString(R.string.companion_selected, label) else label) to { onPick(option) }
        }
        PixelMenuDialog(this, getString(title), rows, focusIndex = options.indexOf(current).coerceAtLeast(0)).show()
    }

    private fun renderSmoothing() {
        val on = SmoothingSettings.consoles.filter { (console, _) -> SmoothingSettings.enabled(this, console) }.map { it.first.label }
        smoothingSummary.text = if (on.isEmpty()) "Off for every console"
        else "On for " + on.joinToString(", ") + ", up to " + SmoothingSettings.rate(this) + " Hz"
    }

    /**
     * Frame smoothing: in-between pictures made from the game's finished frames, so 20 or 30 fps games move at the
     * screen's rate. On or off per console, the screen rate to ask for, how bold, and the on/off note.
     */
    private fun chooseSmoothing(focus: Int = 0) {
        val settings = SmoothingSettings
        val rows = mutableListOf<Pair<String, () -> Unit>>()
        settings.consoles.forEach { (console, _) ->
            val on = settings.enabled(this, console)
            rows += "${console.label}: ${if (on) "On" else "Off"}" to {
                settings.setEnabled(this, console, !on)
                chooseSmoothing(settings.consoles.indexOfFirst { it.first == console })
            }
        }
        val rate = settings.rate(this)
        rows += "Frame rate: $rate fps" to {
            settings.setRate(this, settings.nextRate(rate))
            chooseSmoothing(settings.consoles.size)
        }
        val strength = settings.strength(this)
        rows += "Strength: ${settings.strengths[strength]}" to {
            settings.setStrength(this, (strength + 1) % settings.strengths.size)
            chooseSmoothing(settings.consoles.size + 1)
        }
        val notice = settings.notice(this)
        rows += "Note when toggled: ${if (notice) "Shown" else "Hidden"}" to {
            settings.setNotice(this, !notice)
            chooseSmoothing(settings.consoles.size + 2)
        }
        rows += "Done" to { }
        renderSmoothing()
        PixelMenuDialog(this, "Frame smoothing", rows, focusIndex = focus.coerceIn(0, rows.size - 1)).show()
    }

    private fun renderStudioConnection() {
        studioSummary.text = getString(if (StudioConnectionSettings.enabled(this))
            R.string.studio_connection_summary_on else R.string.studio_connection_summary_off)
    }

    /** A saved choice for the next game opened in this edition. */
    private fun chooseStudioConnection() {
        val options = arrayOf(getString(R.string.studio_connection_off), getString(R.string.studio_connection_on))
        AlertDialog.Builder(this)
            .setTitle(R.string.studio_connection_title)
            .setSingleChoiceItems(options, if (StudioConnectionSettings.enabled(this)) 1 else 0) { dialog, which ->
                StudioConnectionSettings.setEnabled(this, which == 1)
                renderStudioConnection()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** The app-wide color correction; a game can still pick its own in Game settings. */
    private fun chooseColor() = pick(R.string.color_title, ColorCorrection.entries, ColorSettings.default(this), { it.displayName }) {
        ColorSettings.setDefault(this, it)
        colorSummary.text = getString(R.string.shader_summary_current, it.displayName)
    }

    /** Blur toward the top and bottom of the game picture; the next game started uses it. */
    private fun chooseTilt() = pick(R.string.tilt_title, TiltShift.entries, TiltShiftSettings.default(this), { it.displayName }) {
        TiltShiftSettings.setDefault(this, it)
        tiltSummary.text = getString(R.string.shader_summary_current, it.displayName)
    }

    /** FPS and CPU readout over the game; the next game started uses it. */
    private fun choosePerf() = pick(R.string.perf_title, PerfOverlay.entries, PerfOverlaySettings.default(this), { it.displayName }) {
        PerfOverlaySettings.setDefault(this, it)
        perfSummary.text = getString(R.string.shader_summary_current, it.displayName)
    }

    /** How fast games always run, fast-forward aside; the next game started uses it. */
    private fun chooseGameSpeed() = pick(R.string.game_speed_title, com.khumam.gbaduo.player.GameSpeed.SPEEDS,
        com.khumam.gbaduo.player.GameSpeed.get(this), { com.khumam.gbaduo.player.GameSpeed.label(it) }) {
        com.khumam.gbaduo.player.GameSpeed.set(this, it)
        gameSpeedSummary.text = com.khumam.gbaduo.player.GameSpeed.label(it)
    }

    private fun chooseFfSpeed() = pick(R.string.ff_speed_title, com.khumam.gbaduo.player.FastForwardSpeed.SPEEDS,
        com.khumam.gbaduo.player.FastForwardSpeed.get(this), { getString(R.string.ff_speed_value, it) }) {
        com.khumam.gbaduo.player.FastForwardSpeed.set(this, it)
        ffSpeedSummary.text = getString(R.string.ff_speed_value, it)
    }

    /** The shape of the game picture, on whichever screen the game runs. */
    private fun chooseAspect() = pick(R.string.aspect_title, AspectRatio.entries, AspectSettings.default(this), { it.displayName }) {
        AspectSettings.setDefault(this, it)
        aspectSummary.text = getString(R.string.shader_summary_current, it.displayName)
    }

    private fun renderScale() {
        scaleSummary.text = getString(if (ScaleSettings.integer(this)) R.string.scale_on else R.string.scale_off)
    }

    /** On or off; the next game started uses it. */
    private fun chooseScale() = pick(R.string.scale_title, listOf(true, false), ScaleSettings.integer(this),
        { getString(if (it) R.string.scale_on else R.string.scale_off) }) {
        ScaleSettings.setInteger(this, it)
        renderScale()
    }

    /** What the second screen shows while a game runs; the next game started uses it. */
    private fun chooseCompanion() = pick(R.string.companion_title, listOf(CompanionMode.ACTIVE, CompanionMode.BLANK_ART, CompanionMode.OFF),
        CompanionSettings.mode(this), { getString(R.string.picker_option_detail, getString(companionTitle(it)), getString(companionSummary(it))) }) {
        CompanionSettings.setMode(this, it)
        companionSummary.text = getString(companionTitle(it))
    }

    private fun companionTitle(mode: CompanionMode) = when (mode) {
        CompanionMode.OFF -> R.string.companion_off
        CompanionMode.BLANK_ART -> R.string.companion_blank
        CompanionMode.ACTIVE -> R.string.companion_active
    }

    private fun companionSummary(mode: CompanionMode) = when (mode) {
        CompanionMode.OFF -> R.string.companion_off_summary
        CompanionMode.BLANK_ART -> R.string.companion_blank_summary
        CompanionMode.ACTIVE -> R.string.companion_active_summary
    }

    private fun renderAutoState() {
        autoSaveSummary.text = getString(if (AutoState.save(this)) R.string.auto_save_on else R.string.auto_save_off)
        autoLoadSummary.text = getString(if (AutoState.load(this)) R.string.auto_load_on else R.string.auto_load_off)
    }

    private fun chooseAutoSave() = pick(R.string.auto_save_title, listOf(true, false), AutoState.save(this),
        { getString(if (it) R.string.auto_save_on else R.string.auto_save_off) }) {
        AutoState.setSave(this, it)
        renderAutoState()
    }

    private fun chooseAutoLoad() = pick(R.string.auto_load_title, listOf(true, false), AutoState.load(this),
        { getString(if (it) R.string.auto_load_on else R.string.auto_load_off) }) {
        AutoState.setLoad(this, it)
        renderAutoState()
    }

    private fun renderRewind() {
        val rewind = RewindSettings.load(this)
        rewindSummary.text = getString(when {
            HardcoreMode.enabled(this) -> R.string.rewind_hardcore
            rewind.enabled -> R.string.rewind_on
            else -> R.string.rewind_off
        })
        rewindStyleSummary.text = styleName(rewind.screen)
        rewindBufferSummary.text = getString(R.string.rewind_buffer_value, rewind.bufferMb)
        rewindGranularitySummary.text = granularityName(rewind.granularity)
    }

    private fun styleName(screen: Boolean) = getString(if (screen) R.string.rewind_style_screen else R.string.rewind_style_hold)

    private fun chooseRewindStyle() = pick(R.string.rewind_style_title, listOf(true, false), RewindSettings.load(this).screen,
        ::styleName) { screen -> saveRewind { it.copy(screen = screen) } }

    private fun granularityName(frames: Int) =
        if (frames == 1) getString(R.string.rewind_granularity_one) else getString(R.string.rewind_granularity_many, frames)

    private fun saveRewind(change: (RewindSettings) -> RewindSettings) {
        RewindSettings.save(this, change(RewindSettings.load(this)))
        renderRewind()
    }

    private fun chooseRewind() = pick(R.string.rewind_title, listOf(true, false), RewindSettings.load(this).enabled,
        { getString(if (it) R.string.rewind_on else R.string.rewind_off) }) { on ->
        saveRewind { it.copy(enabled = on) }
        if (on && HardcoreMode.enabled(this)) Toast.makeText(this, R.string.rewind_hardcore, Toast.LENGTH_SHORT).show()
    }

    private fun chooseRewindBuffer() = pick(R.string.rewind_buffer_title, RewindSettings.BUFFER_SIZES, RewindSettings.load(this).bufferMb,
        { getString(R.string.rewind_buffer_value, it) }) { mb -> saveRewind { it.copy(bufferMb = mb) } }

    private fun chooseRewindGranularity() = pick(R.string.rewind_granularity_title, RewindSettings.GRANULARITIES,
        RewindSettings.load(this).granularity, ::granularityName) { frames -> saveRewind { it.copy(granularity = frames) } }

    private fun renderWrites() {
        writesSummary.text = getString(when {
            HardcoreMode.enabled(this) -> R.string.pack_writes_hardcore
            CompanionSettings.allowWrites(this) -> R.string.pack_writes_on
            else -> R.string.pack_writes_off
        })
    }

    /** On or off; turning it on still asks first, turning it off is immediate. */
    private fun chooseWrites() {
        if (HardcoreMode.enabled(this)) {
            Toast.makeText(this, R.string.pack_writes_hardcore, Toast.LENGTH_SHORT).show()
            return
        }
        pick(R.string.pack_writes_title, listOf(true, false), CompanionSettings.allowWrites(this),
            { getString(if (it) R.string.pack_writes_on else R.string.pack_writes_off) }) { on ->
            when {
                !on -> { CompanionSettings.setAllowWrites(this, false); renderWrites() }
                !CompanionSettings.allowWrites(this) -> confirmWrites()
            }
        }
    }

    private fun confirmWrites() {
        AlertDialog.Builder(this)
            .setTitle(R.string.pack_writes_confirm_title)
            .setMessage(R.string.pack_writes_confirm)
            .setPositiveButton(R.string.pack_writes_turn_on) { _, _ ->
                CompanionSettings.setAllowWrites(this, true)
                renderWrites()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onStop() {
        RetroAchievements.removeStateListener(raListener)
        super.onStop()
    }
}
