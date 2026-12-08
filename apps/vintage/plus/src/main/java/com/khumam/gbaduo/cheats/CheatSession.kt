package com.khumam.gbaduo.cheats

import java.util.concurrent.atomic.AtomicReference

/** The native side (plus/src/main/cpp/cheats_jni.c). Emu thread only, between frames, while a core is loaded. */
interface CheatBackend {
    /** Replaces the core's cheats with [codes], in order; per code whether the core took it, or null with no game loaded. */
    fun apply(codes: Array<String>): BooleanArray?
}

object CheatNative : CheatBackend {
    init {
        com.khumam.gbaduo.emu.NativeLibs.load()
    }

    external override fun apply(codes: Array<String>): BooleanArray?
}

/**
 * Hands a game's cheats from the menu to the core. The menu calls [request] with the
 * cheats that are on; the emu thread calls [service] between frames and the core gets
 * them there. Hardcore mode never applies any.
 */
class CheatSession(backend: (() -> CheatBackend) = { CheatNative }) {

    /** Not touched until cheats are first applied, so a session alone never loads the native library. */
    private val backend by lazy(backend)

    private val pending = AtomicReference<List<Cheat>?>(null)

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
        val results = backend.apply(cheats.map { it.code }.toTypedArray()) ?: return
        rejected = cheats.filterIndexed { i, _ -> i >= results.size || !results[i] }.mapTo(HashSet()) { it.id }
        onApplied?.invoke()
    }
}
