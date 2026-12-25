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
    /**
     * The cheat for the unpatched Ocarina of Time (app/src/main/cpp/n64/ocarina_fps.h), every frame: keeps it at [fps],
     * 0 for the original. What the game draws at now, or [SixtyFps.NONE] for another game.
     */
    fun ocarina(fps: Int): Int = SixtyFps.NONE
}

object HfrNative : HfrBackend {
    external override fun mode(): Int
    external override fun setMode(mode: Int): Boolean
    external override fun ocarina(fps: Int): Int
}

/**
 * Real 60 fps for N64 games, on and off while playing. Unlike frame smoothing, which guesses pictures in between, the
 * game draws them itself, so it needs something made for that one game:
 * - Ocarina of Time patched with OoT HFR (a ROM patch): its own setting is switched in the game's memory.
 * - Ocarina of Time (USA 1.0) without the patch: a built-in cheat, at 30 or 60 fps.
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

    /** The unpatched Ocarina's cheat: 30, 60, or 0 for off, which it is until chosen. */
    fun ocarina(context: Context): Int = prefs(context).getInt(OCARINA, 0)

    /** What the hotkey turns on: the last one chosen. */
    fun ocarinaChoice(context: Context): Int = prefs(context).getInt(OCARINA_CHOICE, 30)

    /** [crc32]: the game it is for, known only once it runs. */
    fun saveOcarina(context: Context, crc32: Long, fps: Int) {
        val editor = prefs(context).edit().putInt(OCARINA, fps).putLong(OCARINA_CRC, crc32)
        if (fps != 0) editor.putInt(OCARINA_CHOICE, fps)
        editor.apply()
    }

    private const val OCARINA = "ocarina_fps"
    private const val OCARINA_CHOICE = "ocarina_choice"
    private const val OCARINA_CRC = "ocarina_crc"

    private fun key(crc32: Long) = "%08X".format(crc32)

    /**
     * Whether this game is about to run at a higher frame rate, which takes a faster N64 CPU: it has the patch, or a
     * cheat for it that is on ([cheats]: not in hardcore).
     */
    fun expected(context: Context, crc32: Long, activeCheats: List<Cheat>, cheats: Boolean): Boolean =
        crc32 in PATCHED || prefs(context).contains(key(crc32)) || activeCheats.any(::isCheat) ||
            cheats && ocarina(context) != 0 && prefs(context).getLong(OCARINA_CRC, -1) == crc32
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

    /** The unpatched Ocarina's cheat: 30, 60 or 0. Takes effect at the next frame; stays 0 in hardcore. */
    @Volatile var ocarina = 0

    /**
     * The N64 processor's speed, fixed as the game starts, is enough for 60. Without it the cheat stays at 30: the game
     * takes one step per picture, so pictures it can't draw in time would slow it down.
     */
    @Volatile var fastProcessor = false

    /** Whether the running game is the one that cheat is for. */
    @Volatile var isOcarina = false
        private set

    /** Switches between 60 fps and the original. [done] gets the new mode, or NONE for a game without the patch, on the emu thread. */
    fun toggle(done: (Int) -> Unit) = pending.set(done)

    fun service(framesRun: Long) {
        isOcarina = backend.ocarina(if (fastProcessor) ocarina else minOf(ocarina, 30)) != SixtyFps.NONE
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
