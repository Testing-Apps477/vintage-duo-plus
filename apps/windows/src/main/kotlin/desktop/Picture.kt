package desktop

import java.nio.Buffer
import java.nio.ByteBuffer
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/** One finished picture of the game, copied once from the core's own memory (a DS at 8x is 24 MB a frame). */
class Picture private constructor(val width: Int, val height: Int, private val bitmap: Bitmap) {
    val image: Image = Image.makeFromBitmap(bitmap)
    /** Where its RGBA8888 pixels are, until [close]. */
    val address: Long get() = bitmap.peekPixels()!!.addr

    fun close() { image.close(); bitmap.close() }

    companion object {
        private val unsafe = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").run { isAccessible = true; get(null) as sun.misc.Unsafe }
        @Suppress("DEPRECATION")
        private val addressOffset = unsafe.objectFieldOffset(Buffer::class.java.getDeclaredField("address"))

        /** [pixels]: a direct buffer of RGBA8888, rows packed. */
        fun of(pixels: ByteBuffer, width: Int, height: Int): Picture? {
            val size = width.toLong() * height * 4
            if (pixels.capacity() < size) return null
            return drawn(width, height) { target -> unsafe.copyMemory(unsafe.getLong(pixels, addressOffset), target, size); true }
        }

        /** The same without the black border [trim] finds. */
        fun of(pixels: ByteBuffer, width: Int, height: Int, trim: BorderTrim): Picture? {
            if (width <= 0 || height <= 0 || pixels.capacity() < width.toLong() * height * 4) return null
            val from = unsafe.getLong(pixels, addressOffset)
            val part = trim.next(width, height) { x, y -> unsafe.getInt(from + (y.toLong() * width + x) * 4) }
            return drawn(part.width, part.height) { target ->
                val row = part.width * 4L
                for (y in 0 until part.height) unsafe.copyMemory(from + ((part.y + y).toLong() * width + part.x) * 4, target + y * row, row)
                true
            }
        }

        /** [draw] fills the memory at the address it gets with RGBA8888, rows packed; false when it couldn't. */
        fun drawn(width: Int, height: Int, draw: (address: Long) -> Boolean): Picture? {
            if (width <= 0 || height <= 0) return null
            val bitmap = Bitmap()
            if (!bitmap.allocPixels(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE))) return null
            val address = bitmap.peekPixels()?.addr ?: return null
            if (!draw(address)) { bitmap.close(); return null }
            bitmap.setImmutable() // so the image shares it instead of copying it again
            return Picture(width, height, bitmap)
        }
    }
}

/**
 * What the game shows now: its picture, and for the DS the bottom screen's too. [keptWidth] and [keptHeight]: how much of
 * the console's whole picture [main] is, less than 1 where a black border was cut off. [widened]: how many times as wide
 * as the console's own picture it is, with Wide view. [wide]: a PS1 scene drawn for 16:9.
 */
class Frame(val main: Picture, val bottom: Picture? = null, val aspect: Float = main.width.toFloat() / main.height,
            val keptWidth: Float = 1f, val keptHeight: Float = 1f, val widened: Float = 1f, val wide: Boolean = false) {
    /** When the emulator showed it ([System.nanoTime]); 0 once the window has drawn it. */
    @Volatile var shownAt = 0L

    fun close() { main.close(); bottom?.close() }
}
