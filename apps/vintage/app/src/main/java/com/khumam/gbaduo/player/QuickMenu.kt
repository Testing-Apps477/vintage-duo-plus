package com.khumam.gbaduo.player

import android.app.Dialog
import android.content.Context
import com.khumam.gbaduo.R
import com.khumam.gbaduo.emu.EmuThread
import com.khumam.gbaduo.emu.ShaderChoice
import com.khumam.gbaduo.emu.ShaderPreset
import com.khumam.gbaduo.emu.TiltShift
import com.khumam.gbaduo.storage.GameStorage
import java.text.DateFormat
import java.util.Date

/** Pause-and-choose overlay: save/load state slots, game speed, fast-forward speed, cheats, swap disc (PS1), DS, PS1 or N64 performance, frame smoothing, DS screen layout, shader, tilt-shift, integer scaling, restart, quit. */
class QuickMenu(
    private val context: Context,
    private val emu: EmuThread,
    private val states: SaveStates,
    initialShader: ShaderChoice,
    initialTilt: TiltShift,
    initialIntegerScaling: Boolean,
    private val hardcore: Boolean,
    private val onSetFfSpeed: (Int) -> Unit,
    private val onSetGameSpeed: (Int) -> Unit,
    private val onSetShader: (ShaderChoice) -> Unit,
    private val onSetTiltShift: (TiltShift) -> Unit,
    private val onSetIntegerScaling: (Boolean) -> Unit,
    private val onQuit: () -> Unit,
    private val onAchievements: (((() -> Unit)) -> Unit)? = null,
    /** Opens the Cheats screen; it calls back when closed. Not offered in hardcore mode. */
    private val onCheats: (((() -> Unit)) -> Unit)? = null,
    /** Single-screen only: each layout toggle's current label and the action that flips it. */
    private val screenToggles: List<Pair<() -> String, () -> Unit>> = emptyList(),
    /** Opens the DS picture and performance, or PS1 performance, settings; it calls back when closed. */
    private val onPerformance: (((() -> Unit)) -> Unit)? = null,
    /** DS single-screen: the screen layout's current name, and the list to pick another from (calls back when closed). */
    private val screenLayout: Pair<() -> String, ((() -> Unit) -> Unit)>? = null,
    /** Frame smoothing's row: its label now, and its own screen (off, or on at 60, 90 or 120 fps; calls back when closed). */
    private val smoothing: Pair<() -> String, ((() -> Unit) -> Unit)>? = null,
    /** N64: the 60 fps row's label now, and what picking it does (switches it, or says how to get it; calls back when done). */
    private val sixtyFps: Pair<() -> String, ((() -> Unit) -> Unit)>? = null,
    /** Opens the page that copies this game's saves from and to another device; the game goes on when the player is back. */
    private val onTransfer: (() -> Unit)? = null,
) {
    private var ffSpeed = FastForwardSpeed.get(context)
    private var gameSpeed = GameSpeed.get(context)
    private var shader = initialShader
    private var tilt = initialTilt
    private var integerScaling = initialIntegerScaling
    private var dialog: Dialog? = null
    private var externalMenuShowing = false

    /** Shows the companion over the game; set only when it has no screen of its own (see CompanionOverlay). */
    var onShowCompanion: (() -> Unit)? = null

    /** True while the menu (or its slot picker) is open; it has input focus then. */
    val isShowing: Boolean get() = dialog?.isShowing == true || externalMenuShowing

    fun show() {
        emu.paused = true
        // Hardcore mode leaves out save state, load state, game speed, fast-forward and cheats.
        val hidden = QuickMenuItems.hidden(context, com.khumam.gbaduo.emu.Console.current)
        fun on(item: QuickMenuItem) = item.id !in hidden
        val entries = buildList<Pair<String, () -> Unit>> {
            add(context.getString(R.string.resume) to { emu.paused = false })
            if (on(QuickMenuItem.COMPANION)) onShowCompanion?.let { show -> add(context.getString(R.string.companion_show) to show) }   // it keeps the game paused
            if (!hardcore) {
                if (on(QuickMenuItem.SAVE_STATE)) add(context.getString(R.string.save_state) to { showSlotPicker(save = true) })
                if (on(QuickMenuItem.LOAD_STATE)) add(context.getString(R.string.load_state) to { showSlotPicker(save = false) })
                // Only while there is something to undo in this session.
                if (on(QuickMenuItem.UNDO_SAVE) && emu.canUndoSave) add(context.getString(R.string.undo_save_state) to ::undoSave)
                if (on(QuickMenuItem.UNDO_LOAD) && emu.canUndoLoad) add(context.getString(R.string.undo_load_state) to ::undoLoad)
                if (on(QuickMenuItem.GAME_SPEED)) add(context.getString(R.string.game_speed, GameSpeed.label(gameSpeed)) to ::showGameSpeedPicker)
                if (on(QuickMenuItem.FF_SPEED)) add(context.getString(R.string.ff_speed, ffSpeed) to ::showFfSpeedPicker)
                if (onCheats != null && on(QuickMenuItem.CHEATS)) add("Cheats" to ::openCheatsFromMenu)
            }
            if (on(QuickMenuItem.TRANSFER)) onTransfer?.let { add(QuickMenuItem.TRANSFER.label to it) }
            // A PS1 game on more than one disc: swap like opening the lid on the console.
            val discs = if (com.khumam.gbaduo.emu.Console.current == com.khumam.gbaduo.emu.Console.PSX)
                com.khumam.gbaduo.emu.NativeCore.discCount() else 0
            if (discs > 1 && on(QuickMenuItem.SWAP_DISC)) {
                val current = com.khumam.gbaduo.emu.NativeCore.discIndex()
                add(context.getString(R.string.swap_disc, current + 1, discs) to { showDiscPicker(discs, current) })
            }
            if (on(QuickMenuItem.PERFORMANCE)) onPerformance?.let { open ->
                val label = when (com.khumam.gbaduo.emu.Console.current) {
                    com.khumam.gbaduo.emu.Console.PSX -> context.getString(R.string.psx_performance_menu)
                    com.khumam.gbaduo.emu.Console.N64 -> "N64 picture and performance"
                    com.khumam.gbaduo.emu.Console.PSP -> "PSP picture and performance"
                    else -> context.getString(R.string.ds_performance_menu)
                }
                add(label to {
                    externalMenuShowing = true
                    open { externalMenuShowing = false; emu.paused = false }
                })
            }
            if (on(QuickMenuItem.SMOOTHING)) smoothing?.let { (label, open) ->
                add(label() to {
                    externalMenuShowing = true
                    open { externalMenuShowing = false; emu.paused = false }
                })
            }
            if (on(QuickMenuItem.SIXTY_FPS)) sixtyFps?.let { (label, open) ->
                add(label() to {
                    externalMenuShowing = true
                    open { externalMenuShowing = false; emu.paused = false }
                })
            }
            if (on(QuickMenuItem.SHADER)) add(context.getString(R.string.shader_label, shader.displayName) to ::showShaderPicker)
            if (on(QuickMenuItem.TILT)) add(context.getString(R.string.tilt_label, tilt.displayName) to ::showTiltPicker)
            if (on(QuickMenuItem.SCALING)) add(context.getString(if (integerScaling) R.string.scale_label_on else R.string.scale_label_off) to ::toggleIntegerScaling)
            if (on(QuickMenuItem.SCREEN_LAYOUT)) screenLayout?.let { (label, open) ->
                add(label() to {
                    externalMenuShowing = true
                    open { externalMenuShowing = false; emu.paused = false }
                })
            }
            if (on(QuickMenuItem.SCREEN_LAYOUT)) screenToggles.forEach { (label, toggle) -> add(label() to { toggle(); emu.paused = false }) }
            if (on(QuickMenuItem.ACHIEVEMENTS)) onAchievements?.let { open ->
                add("RetroAchievements" to {
                    externalMenuShowing = true
                    open { externalMenuShowing = false; emu.paused = false }
                })
            }
            if (on(QuickMenuItem.RESTART)) add(context.getString(R.string.restart_game) to ::confirmRestart)
            if (on(QuickMenuItem.CUSTOMIZE)) add(QuickMenuItem.CUSTOMIZE.label to { showCustomize() })
            add(context.getString(R.string.quit) to onQuit)
        }

        dialog = PixelMenuDialog(context, context.getString(R.string.quick_menu_title), entries)
            .apply { setOnCancelListener { emu.paused = false } }
            .also { it.show() }
    }

    private fun toast(text: String) = android.os.Handler(android.os.Looper.getMainLooper()).post {
        android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
    }

    /** Puts back what the last save state wrote over (or empties the slot again if it was empty). */
    private fun undoSave() {
        emu.requestUndoSave { ok ->
            toast(context.getString(if (ok) R.string.undo_save_done else R.string.undo_save_failed))
        }
        emu.paused = false
    }

    /** Goes back to the game as it was just before the last load state. */
    private fun undoLoad() {
        emu.requestUndoLoad { ok ->
            toast(context.getString(if (ok) R.string.undo_load_done else R.string.undo_load_failed))
        }
        emu.paused = false
    }

    /** Shows or hides rows of this menu, for the console that is played; Done opens the menu as it is then. */
    private fun showCustomize(focus: Int = 0) {
        val console = com.khumam.gbaduo.emu.Console.current
        val rows = QuickMenuItem.of(console).mapIndexed<QuickMenuItem, Pair<String, () -> Unit>> { index, item ->
            val shown = QuickMenuItems.shown(context, console, item)
            context.getString(if (shown) R.string.quick_menu_item_shown else R.string.quick_menu_item_hidden) + ": ${item.label}" to {
                QuickMenuItems.setShown(context, console, listOf(item), !shown)
                showCustomize(index)
            }
        } + listOf<Pair<String, () -> Unit>>(
            context.getString(R.string.quick_menu_settings_reset) to { QuickMenuItems.reset(context, console); showCustomize() },
            context.getString(R.string.quick_menu_settings_done) to ::show,
        )
        dialog = PixelMenuDialog(context, context.getString(R.string.quick_menu_settings_for, QuickMenuItems.name(console)), rows, focusIndex = focus)
            .apply { setOnCancelListener { this@QuickMenu.show() } }
            .also { it.show() }
    }

    /** Asks first, with the cursor on Cancel, so a stray press can't throw away unsaved progress. */
    private fun confirmRestart() {
        val rows = listOf<Pair<String, () -> Unit>>(
            context.getString(R.string.restart_no) to { emu.paused = false },
            context.getString(R.string.restart_yes) to {
                emu.requestReset()
                emu.paused = false
            },
        )
        dialog = PixelMenuDialog(context, context.getString(R.string.restart_confirm_title), rows)
            .apply { setOnCancelListener { emu.paused = false } }
            .also { it.show() }
    }

    private fun showDiscPicker(count: Int, current: Int) {
        val rows = (0 until count).map { index ->
            val label = com.khumam.gbaduo.emu.NativeCore.discLabel(index)?.substringAfterLast('/')
                ?.let { com.khumam.gbaduo.disc.DiscFiles.stem(it) } ?: "Disc ${index + 1}"
            (if (index == current) "▶ $label" else label) to {
                emu.requestDisc(index) { ok ->
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        android.widget.Toast.makeText(context,
                            if (ok) context.getString(R.string.swap_disc_done, index + 1) else context.getString(R.string.swap_disc_failed),
                            android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                emu.paused = false
            }
        }
        dialog = PixelMenuDialog(context, context.getString(R.string.swap_disc_title), rows, focusIndex = current)
            .apply { setOnCancelListener { emu.paused = false } }
            .also { it.show() }
    }

    /** The speeds to pick from, the current one ticked and under the cursor. */
    private fun showFfSpeedPicker() {
        val speeds = FastForwardSpeed.SPEEDS
        val rows = speeds.map { speed ->
            val label = context.getString(R.string.ff_speed_value, speed)
            (if (speed == ffSpeed) "▶ $label" else label) to {
                ffSpeed = speed
                onSetFfSpeed(speed)
                emu.paused = false
            }
        }
        dialog = PixelMenuDialog(context, context.getString(R.string.ff_speed_title), rows, focusIndex = speeds.indexOf(ffSpeed).coerceAtLeast(0))
            .apply { setOnCancelListener { emu.paused = false } }
            .also { it.show() }
    }

    /** The speed the game always runs at, the current one ticked and under the cursor. */
    private fun showGameSpeedPicker() {
        val speeds = GameSpeed.SPEEDS
        val rows = speeds.map { speed ->
            val label = GameSpeed.label(speed)
            (if (speed == gameSpeed) "▶ $label" else label) to {
                gameSpeed = speed
                onSetGameSpeed(speed)
                emu.paused = false
            }
        }
        dialog = PixelMenuDialog(context, context.getString(R.string.game_speed_title), rows, focusIndex = speeds.indexOf(gameSpeed).coerceAtLeast(0))
            .apply { setOnCancelListener { emu.paused = false } }
            .also { it.show() }
    }

    /** The cheats hotkey: opens the Cheats screen straight from the game (not in hardcore mode). */
    fun openCheats(): Boolean {
        val open = onCheats ?: return false
        if (hardcore || isShowing) return false
        emu.paused = true
        externalMenuShowing = true
        open { externalMenuShowing = false; emu.paused = false }
        return true
    }

    /** The achievements hotkey: opens the achievements list straight from the game, in hardcore mode too. */
    fun openAchievements() {
        val open = onAchievements ?: return
        if (isShowing) return
        emu.paused = true
        externalMenuShowing = true
        open { externalMenuShowing = false; emu.paused = false }
    }

    private fun openCheatsFromMenu() {
        val open = onCheats ?: return
        externalMenuShowing = true
        open { externalMenuShowing = false; emu.paused = false }
    }

    /** Every built-in shader in a list, the current one ticked (a library shader shows first while it's in use). */
    private fun showShaderPicker() {
        val choices = buildList<ShaderChoice> {
            if (shader !is ShaderChoice.Builtin) add(shader)
            ShaderPreset.entries.forEach { add(ShaderChoice.Builtin(it)) }
        }
        val current = choices.indexOfFirst { it == shader }.coerceAtLeast(0)
        val rows = choices.mapIndexed { index, choice ->
            (if (index == current) "▶ ${choice.displayName}" else choice.displayName) to {
                shader = choice
                onSetShader(choice)
                emu.paused = false
            }
        }
        dialog = PixelMenuDialog(context, context.getString(R.string.shader_title), rows, focusIndex = current)
            .apply { setOnCancelListener { emu.paused = false } }
            .also { it.show() }
    }

    private fun showTiltPicker() {
        val all = TiltShift.entries
        val current = all.indexOf(tilt).coerceAtLeast(0)
        val rows = all.mapIndexed { index, choice ->
            (if (index == current) "▶ ${choice.displayName}" else choice.displayName) to {
                tilt = choice
                onSetTiltShift(choice)
                emu.paused = false
            }
        }
        dialog = PixelMenuDialog(context, context.getString(R.string.tilt_title), rows, focusIndex = current)
            .apply { setOnCancelListener { emu.paused = false } }
            .also { it.show() }
    }

    private fun toggleIntegerScaling() {
        integerScaling = !integerScaling
        onSetIntegerScaling(integerScaling)
        emu.paused = false
    }

    private fun showSlotPicker(save: Boolean) {
        val df = DateFormat.getDateTimeInstance()
        val labels = mutableListOf<String>()
        val paths = mutableListOf<String>()
        // Before the slots, so it isn't 999 rows down: the state Auto save writes when the game is left. Saving here overwrites it.
        states.auto?.let {
            labels += context.getString(R.string.state_auto, df.format(Date(it.lastModified())))
            paths += it.absolutePath
        }
        // Loading only: the state made before a companion pack first changed the game.
        if (!save) states.beforePackWrite?.let {
            labels += context.getString(R.string.state_before_pack, df.format(Date(it.lastModified())))
            paths += it.absolutePath
        }

        // Saving offers every slot; loading only the ones with something in them. The cursor starts on the current slot.
        var focus = 0
        val used = states.usedSlots()
        val current = states.currentSlot
        states.slotPath(current)   // makes the states folder once, not once per slot
        for (slot in 1..GameStorage.SLOTS) {
            val saved = used[slot]
            if (!save && saved == null) continue
            if (slot == current) focus = labels.size
            labels += if (saved != null) context.getString(R.string.slot_n, slot) + " — ${df.format(Date(saved))}"
                else context.getString(R.string.slot_empty, slot)
            paths += states.slotFile(slot)
        }

        val rows = labels.mapIndexed<String, Pair<String, () -> Unit>> { which, label ->
            label to {
                emu.requestState(paths[which], save)
                emu.paused = false
            }
        }.ifEmpty { listOf(context.getString(R.string.no_save_states) to { emu.paused = false }) }
        val title = context.getString(if (save) R.string.save_state else R.string.load_state)
        dialog = PixelMenuDialog(context, title, rows, focusIndex = focus)
            .apply { setOnCancelListener { emu.paused = false } }
            .also { it.show() }
    }
}
