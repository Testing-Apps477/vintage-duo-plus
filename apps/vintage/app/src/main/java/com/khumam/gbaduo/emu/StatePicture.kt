package com.khumam.gbaduo.emu

import android.graphics.Bitmap
import android.util.Log
import java.io.File
import java.nio.ByteBuffer

/** The small picture of the game kept beside a save state (`slot3.ss.png`), shown when switching slots. */
object StatePicture {
    private const val TAG = "StatePicture"

    /** Pictures are kept at most this wide and tall (a DS screen each). */
    private const val MAX_SIDE = 400

    /** Emu thread, between frames: keeps the frame on screen as the picture of the state at [statePath]. */
    fun save(statePath: String) {
        val target = File("$statePath.png")
        val temp = File("$statePath.png.tmp")
        val ok = runCatching {
            val bitmap = capture() ?: return@runCatching false
            temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } && temp.renameTo(target)
        }.onFailure { Log.w(TAG, "no picture for the state", it) }.getOrDefault(false)
        if (!ok) {
            temp.delete()
            target.delete() // better none than the last state's
        }
    }

    private fun capture(): Bitmap? {
        val width = NativeCore.frameWidth()
        val height = NativeCore.frameHeight()
        val outWidth = NativeCore.videoWidth().coerceAtMost(MAX_SIDE)
        val outHeight = NativeCore.videoHeight().coerceAtMost(MAX_SIDE)
        if (width <= 0 || height <= 0 || outWidth <= 0 || outHeight <= 0) return null
        val screens = if (Console.current == Console.NDS)
            listOfNotNull(NativeCore.screenBuffer(NativeCore.TOP_SCREEN), NativeCore.screenBuffer(NativeCore.BOTTOM_SCREEN))
        else listOfNotNull(NativeCore.videoBuffer())
        if (screens.isEmpty()) return null
        val pixels = screens.map { shrink(it, width, height, outWidth, outHeight) }.reduce { top, bottom -> top + bottom }
        return Bitmap.createBitmap(pixels, outWidth, outHeight * screens.size, Bitmap.Config.ARGB_8888)
    }

    /** An RGBA frame of [width] x [height] as [outWidth] x [outHeight] opaque ARGB pixels (its alpha may be layer depth). */
    internal fun shrink(frame: ByteBuffer, width: Int, height: Int, outWidth: Int, outHeight: Int): IntArray {
        val out = IntArray(outWidth * outHeight)
        for (y in 0 until outHeight) {
            val row = y * height / outHeight * width
            for (x in 0 until outWidth) {
                val at = (row + x * width / outWidth) * 4
                out[y * outWidth + x] = (0xFF shl 24) or
                    ((frame.get(at).toInt() and 0xFF) shl 16) or
                    ((frame.get(at + 1).toInt() and 0xFF) shl 8) or
                    (frame.get(at + 2).toInt() and 0xFF)
            }
        }
        return out
    }

    /** The shape (width / height) to show a [width] x [height] picture at: a TV console's 4:3, two stacked DS screens, or as it is. */
    fun aspect(console: Console, width: Int, height: Int): Float {
        val screen = console.displayAspect
        return when {
            screen != null -> if (console == Console.NDS) screen / 2 else screen
            width > 0 && height > 0 -> width.toFloat() / height
            else -> console.frameWidth.toFloat() / console.frameHeight
        }
    }
}
