package com.khumam.gbaduo.emu

import java.nio.ByteBuffer

/**
 * Thin JNI wrapper around the loaded console's native core: mGBA for GBA, GB and GBC, snes9x or FCEUmm (through
 * libretro) for SNES and NES, melonDS for the DS, PCSX ReARMed (through libretro) for the PS1,
 * Mupen64Plus-Next for the N64 and PPSSPP for the PSP (both through libretro). Which one is [Console.current] when this is first touched (see
 * [NativeLibs]). One loaded game at a time (process-global). The game's layout size is [Console.frameWidth] x
 * [Console.frameHeight]. Calls marked DS exist only in the DS library, PS1 only in the PS1 library; DS/PS1 in both.
 */
object NativeCore {
    /** DS: [screenBuffer]'s screens. */
    const val TOP_SCREEN = 0
    const val BOTTOM_SCREEN = 1

    init {
        NativeLibs.load()
    }

    external fun selfTest(): Boolean

    /** GBA, SNES and NES: loads [rom] bytes and attaches/creates SRAM at [savePath]. False on failure (bad ROM). */
    external fun load(rom: ByteArray, savePath: String): Boolean

    /**
     * DS: starts the ROM at [romPath] (a file the core reads whole: see RomMount), with its save memory at [savePath].
     * [systemDir] may hold the player's own bios7.bin, bios9.bin and firmware.bin (see DsBios); without them melonDS's
     * free BIOS runs and the game boots directly. [crc32] is the ROM's identity (0: worked out from the ROM), which
     * packs, cheats and [crc32] report. False when the core can't run it.
     *
     * PSP: the game at [romPath] (a file the core reads as it plays), [savePath] the folder that is its memory stick
     * (see PspSaves) and [systemDir] the one with PPSSPP's own files (see PspSystem). Returns once the game has
     * started, a few seconds for a big one.
     */
    external fun loadFile(romPath: String, savePath: String, systemDir: String, crc32: Long): Boolean

    /**
     * PS1: starts the disc at [gamePath] (a file the core reads as it plays: see DiscMount), with the memory card in
     * slot 1 at [savePath] and the BIOS files in [systemDir]. [serial] and [crc32] are the game's identity, which
     * packs, cheats and [gameCode] / [crc32] report. False when the core can't run it.
     */
    external fun loadDisc(gamePath: String, savePath: String, systemDir: String, serial: String, crc32: Long): Boolean

    /** Runs one frame with the given key bitmask (see [GbaKeys]: X and Y are the SNES's and the DS's, or NES turbo A and B). */
    external fun runFrame(keys: Int)

    /** PS1 and N64: whether the last [runFrame] drew a new picture (false for a repeated one). */
    external fun framePresented(): Boolean

    /** N64 and PSP: a number that changes with each new picture in the video buffer (the same number, the same picture). */
    external fun pictureSerial(): Int

    /** N64 and PSP: how many game frames ago the picture in the video buffer was drawn (it comes back from the GPU late). */
    external fun pictureAge(): Int

    /** DS, N64 and PSP, emu thread: the next [runFrame] isn't shown (a fast-forwarded frame), so its picture isn't read back. */
    external fun skipNextReadback()

    /** DS, any thread: the stylus on the bottom screen at ([x], [y]) in DS pixels (0-255, 0-191) while [down]. */
    external fun setTouch(x: Int, y: Int, down: Boolean)

    /** DS, any thread: shuts or opens the DS's lid. */
    external fun setLidClosed(closed: Boolean)

    /**
     * DS/PS1: sets a core option. PS1: a `pcsx_rearmed_*` or `swanstation_*` name (see PsxSettings); null goes back to the core's
     * default. DS (see DsSettings): "renderer" software|opengl, "scale" 1-8, "better_polygons", "threaded",
     * "jit" (from the next game) and "interpolation" on|off. PSP: a `ppsspp_*` name (see PspSettings). Any thread, with or without a game: a running game picks
     * it up at its next frame.
     */
    external fun setOption(key: String, value: String?)

    /**
     * PS1, before [loadDisc]: the emulator the next game runs on, SwanStation or PCSX ReARMed. For SwanStation, the
     * folder of the game's HD textures (null: none) and one for its compiled shaders.
     */
    external fun setPsxEmulator(swanStation: Boolean, hdTextures: String?, cacheDir: String)

    /** PS1: whether the running game is on SwanStation. */
    external fun psxOnSwanStation(): Boolean

    /** PS1: whether the running game is drawn by the GPU; false on SwanStation means Vulkan didn't start. */
    external fun psxOnGpu(): Boolean

    /**
     * PS1 with [psxOnGpu], emu thread: whether 3D games may show more at the sides, for a 16:9 picture. A 2D game, a movie or
     * a room painted on the disc stays 4:3.
     */
    external fun setPsxWidescreen(on: Boolean)

    /** PS1: whether the picture in [videoBuffer] is a 16:9 one. */
    external fun psxPictureWide(): Boolean

    /**
     * PS1 on SwanStation, emu thread: how the scene in [videoBuffer]'s picture moved since the one before, from the shapes
     * the game drew, into [out] (direct, [SCENE_MOTION_BYTES] long). Returns the scene's number, one more for each scene
     * that moved, or 0 when it isn't known.
     */
    external fun sceneMotion(out: ByteBuffer): Int

    /**
     * PS1 on PCSX ReARMed, any thread: saves the pictures the game draws with as PNG files under [folder], in a folder named after
     * the game's serial; null stops. Starts at the running game's next frame, or with the next game.
     */
    external fun setTextureDump(folder: String?)

    /** PS1, any thread: how many pictures the dump has saved so far; -1 when it can't write to its folder. */
    external fun textureDumpCount(): Int

    /** N64 and PSP, any thread: stick [stick] (0 the analog stick, 1 the N64's C buttons) at [x], [y] in -1..1, y down. */
    external fun setAnalog(stick: Int, x: Float, y: Float)

    /** DS: what renders now: 0 the software renderer, else the OpenGL renderer's scale (1-8). */
    external fun activeScale(): Int

    /** The loaded game's frames a second (60.0988 for an NTSC SNES, 59.83 for the DS); 0 without a game. */
    external fun frameRate(): Double

    /** DS/PS1: how many discs the game has (a DS cartridge is one; a PS1 .m3u, multi-disc .pbp or disc set more); 0 without a game. */
    external fun discCount(): Int

    /** DS/PS1: the disc that is in, 0-based. */
    external fun discIndex(): Int

    /** DS/PS1: disc [index]'s label (its file name), or null. */
    external fun discLabel(index: Int): String?

    /** DS/PS1, emu thread, between frames: opens the lid, puts disc [index] in and closes it. */
    external fun setDisc(index: Int): Boolean

    /**
     * DS: direct RGBA8888 buffer holding screen [screen]'s last picture ([TOP_SCREEN] or [BOTTOM_SCREEN]), [frameWidth] x
     * [frameHeight] with no row padding, valid until the next [unload].
     */
    external fun screenBuffer(screen: Int): ByteBuffer?

    /** Direct RGBA8888 buffer holding the last frame (the DS's top screen), [frameWidth] x [frameHeight] with no row padding, valid until the next [unload]. */
    external fun videoBuffer(): ByteBuffer?

    /**
     * N64 on GLideN64, emu thread: the camera the picture in [videoBuffer] was drawn with, into [out] ([CAMERA_VALUES]
     * floats: the 4x4 projection, the viewport's scale and offset, the frame buffer's size). A number that changes with
     * each new camera, or 0 when there is none (ParaLLEl-RDP, or a picture with no 3D in it).
     */
    external fun frameCamera(out: FloatArray): Int

    /** The last frame's width in [videoBuffer] (SNES hi-res: 512; DS: 256 times the OpenGL renderer's scale); 0 without a game. */
    external fun frameWidth(): Int

    /** The last frame's height in [videoBuffer] (SNES interlaced: 448; DS: 192 times the renderer's scale); 0 without a game. */
    external fun frameHeight(): Int

    /**
     * Between frames: the layer probe on or off (GBA only; false when it cannot run). While on, each pixel's alpha in
     * [videoBuffer] is its depth: which of the game's own layers drew it (0 the backdrop, 255 the nearest sprite).
     */
    external fun setLayerDepth(on: Boolean): Boolean

    /**
     * Calls game.lua's `ambient()` into [out] ([AmbientLook.FIELDS] floats): 1 a look, 0 none here or no hook (the plain
     * picture), -1 an error (see [lastGameError]).
     */
    external fun gameAmbient(out: FloatArray): Int

    /** out[0..1] = how far the game's floor has scrolled since the layer probe came on, in game pixels. */
    external fun layerWorld(out: IntArray)

    /** Video output: 240x160 GBA (up to 400 wide with Wide view), 160x144 GB/GBC, 256x224 SNES and NES (up to 384 wide); 0 without a core. */
    external fun videoWidth(): Int

    /**
     * Wide view (GBA, SNES and NES games), between frames. SNES and NES: [width] of the console's 256 columns, up to 384, for a game the
     * core knows; the others stay at 256. GBA: draws the game's 240x160 frame in the middle of a
     * picture [width] x [height] (even, clamped to 240..480 and 160..320; 240x160 = off) and returns the width
     * now in effect. Call [videoWidth], [videoHeight] and `GameView.setVideoSize` afterwards. The margins are painted from game.lua's
     * `wide()` each frame while it holds up; a game with no `wide()` just shows black margins.
     */
    external fun setWide(width: Int, height: Int): Int

    /**
     * Wide view wanted at [width] x [height] (0 x 0: not wanted): while the picture is the game's own 240x160 the
     * core still asks game.lua whether there is a world to show, so [wideShown] and [wideCoverage] keep answering.
     */
    external fun setWideProbe(width: Int, height: Int)

    /** The share (0..1) of the margin area that lies inside the game's map; low in a small room. */
    external fun wideCoverage(): Float

    /** Whether the last frame showed painted margins (or, at 240x160 with a probe set, would have). */
    external fun wideShown(): Boolean

    /** How well game.lua's world predicted the frame's edge columns last frame, 0..1 (for calibration). */
    external fun wideMatch(): Float
    external fun videoHeight(): Int

    /** Fills [out] (interleaved stereo s16) with as many frames as available; returns frame count. */
    external fun audio(out: ShortArray): Int

    /** Between frames: the rate [audio] delivers samples at (the speaker's rate, nudged by AudioOut's rate control). */
    external fun setAudioRate(rate: Double)

    /** DS and PSP: Linux thread ids of the core's own helper threads running now (the DS's software 3D renderer, the PSP itself); see FrameHint. */
    external fun workerThreads(): IntArray

    /** Restarts the loaded game, like the console's reset button. The save file is kept. */
    external fun reset()

    /** Emu thread: the save file has everything the game saved after this, also what it saved just now. */
    external fun flushSave()

    external fun saveState(path: String): Boolean
    external fun loadState(path: String): Boolean
    external fun gameCode(): String
    external fun crc32(): Long

    /** Raw bus reads, any GBA address (including ROM 0x08000000+). 0 if no core loaded. */
    external fun rawRead8(address: Long): Int
    external fun rawRead16(address: Long): Int
    external fun rawRead32(address: Long): Long

    /** GBA EWRAM/IWRAM only; throws when no core or an invalid range is requested. */
    external fun readRam(address: Long, length: Int): ByteArray

    /** Frames run so far on the current core. 0 if no core loaded. */
    external fun frameCounter(): Long
    /** Consumes the pack's latest input.focusUnit request; zero when none. */
    external fun takeScriptFocusUnit(): Int
    /** Consumes one bounded standard-button pulse from a successful Lua tap action. */
    external fun takeScriptButtons(): Int

    /**
     * Replaces any currently-loaded pack script with [source], run in a sandboxed Lua
     * state ([packDir] is where `pack.require` looks for sibling `.lua` modules). Runs
     * the script's top level, then its `init()` if defined. False on any failure —
     * check [lastScriptError] for why.
     */
    external fun loadScript(source: String, packDir: String): Boolean

    /** The manifest variant id both scripts see as `game.variant` from their next load on; null = none. */
    external fun setGameVariant(id: String?)

    /**
     * Runs the loaded script's optional `probe()` once (read-only): null when the pack supports the running ROM (or
     * has no probe), else why not — probe()'s second return value, "" without one, or the error it raised.
     */
    external fun probeScript(): String?

    /**
     * The pack manifest's `writes` as `[start0, end0, start1, end1, ...]` (inclusive addresses), or null when it
     * declares none: from then on `mem.write*` in both sandboxes refuses anything outside them. Kept until set again.
     */
    external fun setWriteRanges(pairs: LongArray?)

    /** Calls the loaded script's `update(ui)`; returns its JSON-serialized table, or null on error. */
    external fun tickScript(): String?

    /** Sets the script's global `ui` table (also passed to `update(ui)`); values are String/Long/Double/Boolean/null. */
    external fun setScriptUi(keys: Array<String>, values: Array<Any?>)

    /**
     * Calls `actions.<name>(args...)`; its result as JSON if it returned a table, else null.
     * [mayWrite]: whether the script's `mem.write*` may change the game during this call
     * (the pack has the memory-write permission and the player allowed it). Outside an
     * action call, writes are always refused, in native code.
     */
    external fun callScriptAction(name: String, args: Array<Any?>, mayWrite: Boolean): String?

    /** Reason the last [loadScript]/[tickScript]/[callScriptAction] call failed, if any. */
    external fun lastScriptError(): String?

    external fun unloadScript()

    /**
     * The pack's game.lua: a second sandbox next to the companion's, run against the game
     * itself. [loadGameScript] replaces any loaded one (top level, then `init()`; false on
     * failure, see [lastGameError]).
     */
    external fun loadGameScript(source: String, packDir: String): Boolean

    external fun unloadGameScript()

    /** Whether game.lua defines a global function [hook] (`"frame"` or `"wide"`). */
    external fun gameHas(hook: String): Boolean

    /**
     * Calls game.lua's `frame({frame, width, left})`. [mayWrite]: whether its `mem.write*` may
     * change the game during this call (the pack has the memory-write permission and the player
     * allowed it); writes are refused at every other time, in native code. False on an error.
     */
    external fun gameFrame(frame: Long, width: Int, height: Int, left: Int, top: Int, mayWrite: Boolean): Boolean

    /** Reason the last game.lua load or hook call failed, if any. */
    external fun lastGameError(): String?

    /** `[width, height, ...ARGB8888 pixels]` for a `"gfx:..."` key from `gfx.decode`, or null if unknown. */
    external fun nativeImage(key: String): IntArray?

    external fun unload()
}

/** Key bitmask values (bit index matches mGBA's GBA_KEY_* enum, and the DS's own key bits as melonDS takes them). */
object GbaKeys {
    const val A = 1 shl 0
    const val B = 1 shl 1
    const val SELECT = 1 shl 2
    const val START = 1 shl 3
    const val RIGHT = 1 shl 4
    const val LEFT = 1 shl 5
    const val UP = 1 shl 6
    const val DOWN = 1 shl 7
    const val R = 1 shl 8
    const val L = 1 shl 9
    // SNES and DS X and Y; on the NES, turbo A and turbo B. The GBA has neither.
    const val X = 1 shl 10
    const val Y = 1 shl 11
    // The PlayStation's second shoulder buttons and the sticks' buttons (DualShock games only).
    const val L2 = 1 shl 12
    const val R2 = 1 shl 13
    const val L3 = 1 shl 14
    const val R3 = 1 shl 15

    /** Every button bit. */
    const val ALL = 0xfff
}

/** The app's own reads of a PlayStation disc (the core reads it on its own while it plays): disc.c, in its own library so any process can use it. */
object NativeDisc {
    init {
        System.loadLibrary("vdp_disc")
    }

    /** The serial ("SLUS-00892") of the disc at [path] (.cue, .chd, .iso, .pbp, or an .m3u's first disc); null if none. Blocking. */
    @JvmStatic external fun serial(path: String): String?

    /** Opens the .chd at [path] to read what is on the disc (see PspDisc); 0 when it can't be. Close it with [chdClose]. */
    @JvmStatic external fun chdOpen(path: String): Long

    /** Up to [length] of the disc's bytes at [position] (2048 to a sector) into [out]; how many, 0 or less at the end. */
    @JvmStatic external fun chdRead(handle: Long, position: Long, out: ByteArray, offset: Int, length: Int): Int

    @JvmStatic external fun chdClose(handle: Long)
}
