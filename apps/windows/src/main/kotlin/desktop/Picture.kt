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

    /** The same number for the same pixels, and in practice only for those. */
    fun fingerprint(): Long {
        val from = address
        val longs = width.toLong() * height / 2
        var a = width.toLong(); var b = height.toLong(); var c = 3L; var d = 4L
        var i = 0L
        while (i + 4 <= longs) { // four at a time: one after the other takes three times as long
            val at = from + i * 8
            a = (a xor unsafe.getLong(at)) * PRIME
            b = (b xor unsafe.getLong(at + 8)) * PRIME
            c = (c xor unsafe.getLong(at + 16)) * PRIME
            d = (d xor unsafe.getLong(at + 24)) * PRIME
            // Multiplying only carries upwards: without this the top bits would soon forget where they came from.
            a = a xor (a ushr 32); b = b xor (b ushr 32); c = c xor (c ushr 32); d = d xor (d ushr 32)
            i += 4
        }
        for (pixel in i * 2 until width.toLong() * height) a = (a xor unsafe.getInt(from + pixel * 4).toLong()) * PRIME
        return ((a * 31 + b) * 31 + c) * 31 + d
    }

    fun close() { image.close(); bitmap.close() }

    companion object {
        private const val PRIME = -0x61c8864680b583ebL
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
        fun of(pixels: ByteBuffer, width: Int, height: Int, trim: BorderTrim, kept: (BorderTrim.Part) -> Unit = {}): Picture? {
            if (width <= 0 || height <= 0 || pixels.capacity() < width.toLong() * height * 4) return null
            val from = unsafe.getLong(pixels, addressOffset)
            val part = trim.next(width, height) { x, y -> unsafe.getInt(from + (y.toLong() * width + x) * 4) }
            kept(part)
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
 * the console's whole picture [main] is, less than 1 where a black border was cut off; it starts at [keptLeft] and [keptTop]. [widened]: how many times as wide
 * as the console's own picture it is, with Wide view. [wide]: a PS1 scene drawn for 16:9.
 */
class Frame(val main: Picture, val bottom: Picture? = null, val aspect: Float = main.width.toFloat() / main.height,
            val keptWidth: Float = 1f, val keptHeight: Float = 1f, val widened: Float = 1f, val wide: Boolean = false,
            val keptLeft: Float = 0f, val keptTop: Float = 0f) {
    /** When the emulator showed it ([System.nanoTime]); 0 once the window has drawn it. */
    @Volatile var shownAt = 0L

    /** The same number for a frame that looks the same. */
    fun fingerprint(): Long =
        listOf(main.fingerprint(), bottom?.fingerprint() ?: 0L, keptWidth, keptHeight, widened, wide).fold(7L) { all, it -> all * 31 + if (it is Long) it else it.hashCode().toLong() }

    fun close() { main.close(); bottom?.close() }
}
