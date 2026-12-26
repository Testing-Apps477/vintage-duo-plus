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

/** What the game shows now: its picture, and for the DS the bottom screen's too. */
class Frame(val main: Picture, val bottom: Picture? = null, val aspect: Float = main.width.toFloat() / main.height) {
    fun close() { main.close(); bottom?.close() }
}
