package com.khumam.gbaduo.emu

/**
 * The systems this app runs, each with its own native library (libvdp_<id>.so) built from app/src/main/cpp/<id>.
 * GBA covers GB and GBC too (mGBA runs all three).
 */
enum class Console(
    val id: String,
    val label: String,
    /** The game's picture as the app lays it out. */
    val frameWidth: Int,
    val frameHeight: Int,
    /** The shape the console's screen showed the picture at (a TV's, or the DS's 4:3), or null for the GBA's square pixels. */
    val displayAspect: Float?,
    /** Every button bit the core reads (see [GbaKeys]). */
    val keyMask: Int,
    /** RetroArch's cheat database folder (libretro-database/cht) for this console's games. */
    val retroArchCheatFolder: String,
    /** This console's own pack catalog in this repository. */
    val packCatalogUrl: String,
) {
    GBA("gba", "GBA", 240, 160, null, 0x3ff, "Nintendo - Game Boy Advance", catalog("gba")),
    SNES("snes", "SNES", 256, 224, 4f / 3f, GbaKeys.ALL, "Nintendo - Super Nintendo Entertainment System", catalog("snes")),
    NES("nes", "NES", 256, 224, 4f / 3f, GbaKeys.ALL, "Nintendo - Nintendo Entertainment System", catalog("nes")),
    /** One DS screen; the game has two (see NativeCore.screenBuffer). */
    NDS("nds", "DS", 256, 192, 4f / 3f, GbaKeys.ALL, "Nintendo - Nintendo DS", catalog("nds")),
    /** A TV picture: 256 to 640 wide and 224 to 480 tall, every mode shown at 4:3. L2/R2/L3/R3 too. */
    PSX("psx", "PS1", 320, 240, 4f / 3f, 0xffff, "Sony - PlayStation", catalog("ps1")),
    /**
     * A 4:3 TV picture, drawn by GLideN64 at N64 settings' resolution. Its buttons on the [GbaKeys] bits: A, B, L, R,
     * Start, the D-pad, L2 = Z, X = C-up, Y = C-left, L3 = C-down, R3 = C-right; the stick is NativeCore.setAnalog.
     */
    N64("n64", "N64", 320, 240, 4f / 3f, 0xffff and GbaKeys.SELECT.inv() and GbaKeys.R2.inv(), "Nintendo - Nintendo 64", catalog("n64")),
    /**
     * The PSP's own wide screen, drawn by PPSSPP at PSP settings' resolution. A is Circle, B Cross, X Triangle and Y
     * Square, as on the PS1; the analog stick is NativeCore.setAnalog.
     */
    PSP("psp", "PSP", 480, 272, 480f / 272f, GbaKeys.ALL, "Sony - PlayStation Portable", catalog("psp")),
    ;

    val library: String get() = "vdp_$id"

    /** Frames that may be drawn at more than their size (SNES hi-res and interlaced modes, the DS renderer's scale). */
    val tvConsole: Boolean get() = displayAspect != null

    /** The console has an analog stick (NativeCore.setAnalog). */
    val hasStick: Boolean get() = this == N64 || this == PSP

    /**
     * Its pictures are drawn by the GPU and read back a little late: heavier, more uneven frames, and a game at 20 or
     * 30 fps gives the same picture again (NativeCore.pictureSerial).
     */
    val drawnByGpu: Boolean get() = this == N64 || this == PSP

    companion object {
        /**
         * The console of the game this process is playing, or was last asked to load. Set before anything touches
         * [NativeCore]; screens with no game (the library, settings) leave it at its last value.
         */
        @Volatile
        var current: Console = GBA

        fun byId(id: String?): Console? = entries.firstOrNull { it.id == id }

        private const val PREFS = "console"
        private const val KEY_LAST = "last"

        /** At start-up: the console last played, so screens that load a library (settings) pick the likeliest one. */
        fun restore(context: android.content.Context) {
            byId(context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getString(KEY_LAST, null))
                ?.let { if (NativeLibs.loaded == null) current = it }
        }

        fun remember(context: android.content.Context, console: Console) {
            context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putString(KEY_LAST, console.id).apply()
        }
    }
}

private fun catalog(id: String) = "https://raw.githubusercontent.com/Testing-Apps477/vintage-duo-plus/refs/heads/main/plus/$id/companions.json"

/**
 * Loads one console's native library. Every library exports the same JNI calls, so a process can hold only one:
 * the first console asked for wins, and playing another needs a fresh process (see PlayerActivity's restart).
 */
object NativeLibs {
    @Volatile
    var loaded: Console? = null
        private set

    @Synchronized
    fun load(console: Console = Console.current) {
        if (loaded != null) return
        System.loadLibrary(console.library)
        loaded = console
    }

    /** True when [console]'s library is the loaded one, or none is loaded yet. */
    fun canRun(console: Console): Boolean = loaded == null || loaded == console
}
