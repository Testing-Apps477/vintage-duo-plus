package com.khumam.gbaduo.cheats

import java.util.concurrent.atomic.AtomicReference

/** The native side (plus/src/main/cpp/cheats_jni.c). Emu thread only, between frames, while a core is loaded. */
interface CheatBackend {
    /** Replaces the core's cheats with [codes], in order; per code whether the core took it, or null with no game loaded. */
    fun apply(codes: Array<String>): BooleanArray?

    /** Turns off the cheat at [index] of the ones the core took, putting back what it had overwritten (N64 only). */
    fun undo(index: Int) {}
}

object CheatNative : CheatBackend {
    init {
        com.khumam.gbaduo.emu.NativeLibs.load()
    }

    external override fun apply(codes: Array<String>): BooleanArray?
    external override fun undo(index: Int)
}

/**
 * Hands a game's cheats from the menu to the core. The menu calls [request] with the
 * cheats that are on; the emu thread calls [service] between frames and the core gets
 * them there. Hardcore mode never applies any.
 */
class CheatSession(
    backend: (() -> CheatBackend) = { CheatNative },
    /** The cheats whose codes are undone, not just left out, when they go off (N64 only: 60 fps codes change the game's own code). */
    private val undone: (Cheat) -> Boolean = { false },
) {

    /** Not touched until cheats are first applied, so a session alone never loads the native library. */
    private val backend by lazy(backend)

    private val pending = AtomicReference<List<Cheat>?>(null)

    /** Where in the core's list the cheats to undo are now. */
    private var toUndo: List<Int> = emptyList()

    /** Ids of cheats on now whose code the core didn't take (a typo, or a code for another device). */
    @Volatile var rejected: Set<Long> = emptySet()
        private set

    /** Called on the emu thread after cheats were applied. */
    @Volatile var onApplied: (() -> Unit)? = null

    /** The cheats that should be on from now: [CheatList.active]. */
    fun request(active: List<Cheat>) = pending.set(active)

    /** Emu thread, between frames. */
    fun service(hardcore: Boolean) {
        val cheats = pending.getAndSet(null) ?: return
        if (hardcore) return
        // Before the core forgets them. Those still on go in again below.
        toUndo.forEach(backend::undo)
        toUndo = emptyList()
        val results = backend.apply(cheats.map { it.code }.toTypedArray()) ?: return
        rejected = cheats.filterIndexed { i, _ -> i >= results.size || !results[i] }.mapTo(HashSet()) { it.id }
        // The core counts only the ones it took.
        toUndo = cheats.filterIndexed { i, _ -> i < results.size && results[i] }
            .mapIndexedNotNull { i, cheat -> i.takeIf { undone(cheat) } }
        onApplied?.invoke()
    }
}
