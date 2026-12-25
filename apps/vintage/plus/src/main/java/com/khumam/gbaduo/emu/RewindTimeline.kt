package com.khumam.gbaduo.emu

import android.graphics.Bitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer

/** One picture on the rewind screen. [point] is the recorded state it goes back to, or [NOW] for the game as it is. */
class RewindShot<P>(val point: Long, val frame: Long, val picture: P) {
    companion object {
        const val NOW = -1L
    }
}

/**
 * The history behind the rewind screen, on the emu thread: every [everyFrames] played frames a state and a picture of
 * the game at that moment. Looking through them never touches the game; [goTo] is the only thing that moves it.
 */
class RewindTimeline<P : Any>(
    private val backend: RewindBackend,
    private val everyFrames: Int,
    private val pictureBytes: Long,
    private val takePicture: () -> P?,
    private val sizeOf: (P) -> Int,
) {
    private val shots = ArrayDeque<RewindShot<P>>()
    private var used = 0L
    private var frame = 0L
    private var sincePoint = 0

    /** After every frame the player played. */
    fun afterFrame() {
        frame++
        if (++sincePoint < everyFrames) return
        val point = backend.mark()
        if (point < 0) return // tried again at the next frame
        sincePoint = 0
        val picture = takePicture() ?: return
        shots.addLast(RewindShot(point, frame, picture))
        used += sizeOf(picture)
        while (shots.size > 1 && (used > pictureBytes || shots.size > MAX_SHOTS)) dropFirst()
    }

    /** The moments that can be gone back to, oldest first, ending with the game as it is now; null when there are none yet. */
    fun shots(): List<RewindShot<P>>? {
        val oldest = backend.oldestPoint()
        while (shots.isNotEmpty() && shots.first().point < oldest) dropFirst()
        val past = shots.filter { it.frame < frame }
        if (past.isEmpty()) return null
        val now = takePicture() ?: return null
        return past + RewindShot(RewindShot.NOW, frame, now)
    }

    /** Puts the game at [shot]; the moments after it are forgotten. False when it is no longer there. */
    fun goTo(shot: RewindShot<P>): Boolean {
        if (shot.point == RewindShot.NOW) return true
        if (!backend.loadPoint(shot.point)) return false
        while (shots.isNotEmpty() && shots.last().point > shot.point) used -= sizeOf(shots.removeLast().picture)
        frame = shot.frame
        sincePoint = 0
        return true
    }

    fun stop() {
        shots.clear()
        used = 0
        backend.stop()
    }

    private fun dropFirst() { used -= sizeOf(shots.removeFirst().picture) }

    companion object {
        /** Two minutes of half seconds; the memory chosen in Settings is normally reached first. */
        const val MAX_SHOTS = 240

        private const val WHOLE_STATE_BYTES = 20L * 1024 * 1024

        /** Null when rewind is off or set to hold, the game runs in hardcore mode, or the history could not be made. */
        fun <P : Any> start(
            settings: RewindSettings?,
            hardcore: Boolean,
            console: Console,
            takePicture: () -> P?,
            sizeOf: (P) -> Int,
            backend: RewindBackend = RewindNative,
            bigStates: Boolean = console == Console.NDS || console == Console.N64,
        ): RewindTimeline<P>? {
            if (settings == null || !settings.enabled || !settings.screen || hardcore) return null
            // The memory chosen in Settings, shared: a quarter for the pictures, the rest for the states.
            val pictures = settings.bufferBytes / 4
            // One whole state is always kept; the DS's, N64's and SwanStation's alone would fill the smaller buffers.
            val whole = if (bigStates) WHOLE_STATE_BYTES else 0
            if (!backend.start(settings.bufferBytes - pictures + whole)) return null
            return RewindTimeline(backend, everyFrames(console), pictures, takePicture, sizeOf)
        }

        /** The bigger consoles' states are megabytes each: one a second instead of two, so they reach further back. */
        fun everyFrames(console: Console): Int = when (console) {
            Console.NDS, Console.PSX, Console.N64 -> 60
            else -> 30
        }
    }
}

/** The game's picture at one moment: one screen, or the DS's top and bottom. */
class RewindPicture(val screens: List<Bitmap>) {
    val bytes: Int get() = screens.sumOf { it.byteCount }

    /** The DS screen [index], or the only screen. */
    fun screen(index: Int): Bitmap = screens.getOrElse(index) { screens[0] }

    companion object {
        /** Pictures are kept at most this wide and tall. */
        private const val MAX_SIDE = 400

        /** Emu thread, between frames: the frame on screen now, at the console's own size. */
        fun take(): RewindPicture? {
            val width = NativeCore.frameWidth()
            val height = NativeCore.frameHeight()
            val outWidth = NativeCore.videoWidth().coerceAtMost(MAX_SIDE)
            val outHeight = NativeCore.videoHeight().coerceAtMost(MAX_SIDE)
            if (width <= 0 || height <= 0 || outWidth <= 0 || outHeight <= 0) return null
            val buffers = if (Console.current == Console.NDS)
                listOfNotNull(NativeCore.screenBuffer(NativeCore.TOP_SCREEN), NativeCore.screenBuffer(NativeCore.BOTTOM_SCREEN))
            else listOfNotNull(NativeCore.videoBuffer())
            if (buffers.isEmpty()) return null
            return RewindPicture(buffers.map {
                Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.RGB_565).apply {
                    copyPixelsFromBuffer(ShortBuffer.wrap(shrink(it, width, height, outWidth, outHeight)))
                }
            })
        }

        /** An RGBA frame of [width] x [height] as [outWidth] x [outHeight] RGB565 pixels, read a row at a time. */
        internal fun shrink(frame: ByteBuffer, width: Int, height: Int, outWidth: Int, outHeight: Int): ShortArray {
            val pixels = frame.duplicate().apply { clear() }.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
            val row = IntArray(width)
            val out = ShortArray(outWidth * outHeight)
            for (y in 0 until outHeight) {
                pixels.position(y * height / outHeight * width)
                pixels.get(row)
                for (x in 0 until outWidth) {
                    val p = row[x * width / outWidth]
                    out[y * outWidth + x] = (((p and 0xF8) shl 8) or ((p shr 5) and 0x7E0) or ((p shr 19) and 0x1F)).toShort()
                }
            }
            return out
        }

        /** [bitmap]'s pixels as the RGBA bytes a [GameView] shows, into [out]. */
        fun fill(bitmap: Bitmap, out: ByteBuffer) {
            out.clear()
            bitmap.copy(Bitmap.Config.ARGB_8888, false).copyPixelsToBuffer(out)
            out.clear()
        }
    }
}
