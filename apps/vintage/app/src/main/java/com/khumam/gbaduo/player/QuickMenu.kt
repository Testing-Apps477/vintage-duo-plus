package com.khumam.gbaduo.player

import android.app.Dialog
import android.content.Context
import com.khumam.gbaduo.R
import com.khumam.gbaduo.emu.EmuThread
import com.khumam.gbaduo.emu.ShaderChoice
import com.khumam.gbaduo.emu.ShaderPreset
import com.khumam.gbaduo.emu.TiltShift
import java.text.DateFormat
import java.util.Date

/** Pause-and-choose overlay: save/load state slots, fast-forward speed, cheats, DS picture and performance, DS screen layout, shader, tilt-shift, integer scaling, restart, quit. */
class QuickMenu(
    private val context: Context,
    private val emu: EmuThread,
    private val states: SaveStates,
    initialShader: ShaderChoice,
    initialTilt: TiltShift,
    initialIntegerScaling: Boolean,
    private val hardcore: Boolean,
    private val onSetFfSpeed: (Int) -> Unit,
    private val onSetShader: (ShaderChoice) -> Unit,
    private val onSetTiltShift: (TiltShift) -> Unit,
    private val onSetIntegerScaling: (Boolean) -> Unit,
    private val onQuit: () -> Unit,
    private val onAchievements: (((() -> Unit)) -> Unit)? = null,
    /** Opens the Cheats screen; it calls back when closed. Not offered in hardcore mode. */
    private val onCheats: (((() -> Unit)) -> Unit)? = null,
    /** Single-screen only: each layout toggle's current label and the action that flips it. */
    private val screenToggles: List<Pair<() -> String, () -> Unit>> = emptyList(),
    /** Opens the DS picture and performance settings; it calls back when closed. */
    private val onPerformance: (((() -> Unit)) -> Unit)? = null,
    /** DS single-screen: the screen layout's current name, and the list to pick another from (calls back when closed). */
    private val screenLayout: Pair<() -> String, ((() -> Unit) -> Unit)>? = null,
) {
    private var ffSpeed = 2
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
        // Hardcore mode leaves out save state, load state, fast-forward and cheats.
        val entries = buildList<Pair<String, () -> Unit>> {
            add(context.getString(R.string.resume) to { emu.paused = false })
            onShowCompanion?.let { show -> add(context.getString(R.string.companion_show) to show) }   // it keeps the game paused
            if (!hardcore) {
                add(context.getString(R.string.save_state) to { showSlotPicker(save = true) })
                add(context.getString(R.string.load_state) to { showSlotPicker(save = false) })
                add(context.getString(R.string.ff_speed, ffSpeed) to ::cycleFfSpeed)
                onCheats?.let { open ->
                    add("Cheats" to {
                        externalMenuShowing = true
                        open { externalMenuShowing = false; emu.paused = false }
                    })
                }
            }
            onPerformance?.let { open ->
                add(context.getString(R.string.ds_performance_menu) to {
                    externalMenuShowing = true
                    open { externalMenuShowing = false; emu.paused = false }
                })
            }
            add(context.getString(R.string.shader_label, shader.displayName) to ::cycleShader)
            add(context.getString(R.string.tilt_label, tilt.displayName) to ::cycleTiltShift)
            add(context.getString(if (integerScaling) R.string.scale_label_on else R.string.scale_label_off) to ::toggleIntegerScaling)
            screenLayout?.let { (label, open) ->
                add(label() to {
                    externalMenuShowing = true
                    open { externalMenuShowing = false; emu.paused = false }
                })
            }
            screenToggles.forEach { (label, toggle) -> add(label() to { toggle(); emu.paused = false }) }
            onAchievements?.let { open ->
                add("RetroAchievements" to {
                    externalMenuShowing = true
                    open { externalMenuShowing = false; emu.paused = false }
                })
            }
            add(context.getString(R.string.restart_game) to ::confirmRestart)
            add(context.getString(R.string.quit) to onQuit)
        }

        dialog = PixelMenuDialog(context, context.getString(R.string.quick_menu_title), entries)
            .apply { setOnCancelListener { emu.paused = false } }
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

    private fun cycleFfSpeed() {
        ffSpeed = when (ffSpeed) { 2 -> 3; 3 -> 4; else -> 2 }
        onSetFfSpeed(ffSpeed)
        emu.paused = false
    }

    private fun cycleShader() {
        // The built-ins cycle in order; from a library shader the next step is the first built-in.
        shader = ShaderChoice.Builtin((shader as? ShaderChoice.Builtin)?.let { ShaderPreset.next(it.preset) } ?: ShaderPreset.entries.first())
        onSetShader(shader)
        emu.paused = false
    }

    private fun cycleTiltShift() {
        val all = TiltShift.entries
        tilt = all[(all.indexOf(tilt) + 1) % all.size]
        onSetTiltShift(tilt)
        emu.paused = false
    }

    private fun toggleIntegerScaling() {
        integerScaling = !integerScaling
        onSetIntegerScaling(integerScaling)
        emu.paused = false
    }

    private fun showSlotPicker(save: Boolean) {
        val df = DateFormat.getDateTimeInstance()
        val labels = (1..9).map { slot ->
            if (states.slotExists(slot)) context.getString(R.string.slot_n, slot) + " — ${df.format(Date(states.slotModified(slot)))}"
            else context.getString(R.string.slot_empty, slot)
        }.toMutableList()
        val paths = (1..9).map { states.slotPath(it) }.toMutableList()
        // After slot 9: the state Auto save writes when the game is left. Saving here overwrites it.
        states.auto?.let {
            labels += context.getString(R.string.state_auto, df.format(Date(it.lastModified())))
            paths += it.absolutePath
        }
        // Loading only: the state made before a companion pack first changed the game.
        if (!save) states.beforePackWrite?.let {
            labels += context.getString(R.string.state_before_pack, df.format(Date(it.lastModified())))
            paths += it.absolutePath
        }

        val rows = labels.mapIndexed { which, label ->
            label to {
                emu.requestState(paths[which], save)
                emu.paused = false
            }
        }
        val title = context.getString(if (save) R.string.save_state else R.string.load_state)
        dialog = PixelMenuDialog(context, title, rows)
            .apply { setOnCancelListener { emu.paused = false } }
            .also { it.show() }
    }
}
