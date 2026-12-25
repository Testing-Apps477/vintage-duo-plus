package com.khumam.gbaduo.n64

import android.content.Context
import com.khumam.gbaduo.cheats.Cheat
import java.util.concurrent.atomic.AtomicReference

/** The setting inside OoT HFR, the 60 fps patch for Ocarina of Time (app/src/main/cpp/n64/hfr.h). */
interface HfrBackend {
    /** One of [SixtyFps]'s modes, or [SixtyFps.NONE] when the game doesn't have the patch. */
    fun mode(): Int
    /** Emu thread only, between frames. */
    fun setMode(mode: Int): Boolean
}

object HfrNative : HfrBackend {
    external override fun mode(): Int
    external override fun setMode(mode: Int): Boolean
}

/**
 * Real 60 fps for N64 games, on and off while playing. Unlike frame smoothing, which guesses pictures in between, the
 * game draws them itself, so it needs something made for that one game:
 * - Ocarina of Time patched with OoT HFR (a ROM patch): its own setting is switched in the game's memory.
 * - Any other game: a cheat code with "60 fps" in its name, switched like the Cheats screen does.
 */
object SixtyFps {
    const val NONE = -1
    /** The original 20 fps. */
    const val STANDARD = 0
    /** Up to 60 fps, evenly paced. */
    const val SMOOTHED = 2
    const val VARIABLE = 3

    const val PATCH_PAGE = "https://64-bites.github.io/oot-hfr/"

    /** The ROMs OoT HFR 0.7.0 makes (plain, shadows, text speed, both), known before their first start. */
    private val PATCHED = setOf(0x4A04B357L, 0x83FC04C9L, 0x5C1EA2EEL, 0xA6BE7615L)

    private val NAME = Regex("""(?<!\d)60\s*-?\s*(fps|frames)""", RegexOption.IGNORE_CASE)

    fun isOn(mode: Int) = mode >= SMOOTHED

    /** What the switch goes to from [mode]; on is the evenly paced one. */
    fun toggled(mode: Int) = if (isOn(mode)) STANDARD else SMOOTHED

    fun isCheat(cheat: Cheat) = NAME.containsMatchIn(cheat.description)

    private fun prefs(context: Context) = context.getSharedPreferences("n64_60fps", Context.MODE_PRIVATE)

    /** The patch's setting this game was last played with; 60 fps the first time. */
    fun saved(context: Context, crc32: Long): Int = prefs(context).getInt(key(crc32), SMOOTHED)

    fun save(context: Context, crc32: Long, mode: Int) = prefs(context).edit().putInt(key(crc32), mode).apply()

    private fun key(crc32: Long) = "%08X".format(crc32)

    /** Whether this game is about to run at 60 fps, which takes a faster N64 CPU: it has the patch, or a 60 fps cheat that is on. */
    fun expected(context: Context, crc32: Long, activeCheats: List<Cheat>): Boolean =
        crc32 in PATCHED || prefs(context).contains(key(crc32)) || activeCheats.any(::isCheat)
}

/**
 * The patch's setting during one game. The emu thread calls [service] between frames, also while paused, and [stopped]
 * at the end; [toggle] may be called from any thread.
 */
class SixtyFpsSession(
    private val saved: Int,
    private val save: (Int) -> Unit,
    private val backend: HfrBackend = HfrNative,
) {
    private val pending = AtomicReference<((Int) -> Unit)?>(null)
    private var restored = false

    /** Switches between 60 fps and the original. [done] gets the new mode, or NONE for a game without the patch, on the emu thread. */
    fun toggle(done: (Int) -> Unit) = pending.set(done)

    fun service(framesRun: Long) {
        // The game reads its own saved setting in its first second; the one last played with goes in after that.
        if (!restored && framesRun >= RESTORE_FRAME) {
            restored = true
            val mode = backend.mode()
            if (mode != SixtyFps.NONE && mode != saved) backend.setMode(saved)
        }
        val done = pending.getAndSet(null) ?: return
        val mode = backend.mode()
        if (mode == SixtyFps.NONE) return done(SixtyFps.NONE)
        restored = true
        val next = SixtyFps.toggled(mode)
        if (backend.setMode(next)) save(next)
        done(backend.mode())
    }

    /** Before the core lets go of the game: keeps the setting, which the game's own Options can change too. */
    fun stopped() {
        if (!restored) return
        backend.mode().let { if (it != SixtyFps.NONE) save(it) }
    }

    companion object {
        const val RESTORE_FRAME = 90L
    }
}
