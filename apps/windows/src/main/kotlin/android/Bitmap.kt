package android.graphics

import java.nio.ByteBuffer
import java.nio.ShortBuffer
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/** The rewind screen's small pictures of the game. */
class Bitmap private constructor(val width: Int, val height: Int) {
    enum class Config { RGB_565, ARGB_8888 }

    private var pixels = ByteArray(0)
    val byteCount: Int get() = width * height * 2

    /** Made when it is first shown: most of them never are. */
    val image: Image by lazy { Image.makeRaster(ImageInfo(width, height, ColorType.RGB_565, ColorAlphaType.OPAQUE), pixels, width * 2) }

    fun copyPixelsFromBuffer(source: ShortBuffer) {
        pixels = ByteArray(byteCount)
        for (i in 0 until width * height) {
            val p = source.get(i).toInt()
            pixels[i * 2] = p.toByte()
            pixels[i * 2 + 1] = (p shr 8).toByte()
        }
    }

    fun copy(config: Config, mutable: Boolean) = this

    /** As RGBA8888. */
    fun copyPixelsToBuffer(target: ByteBuffer) {
        for (i in 0 until width * height) {
            val p = (pixels[i * 2].toInt() and 0xff) or ((pixels[i * 2 + 1].toInt() and 0xff) shl 8)
            target.put(((p shr 11) * 255 / 31).toByte()).put(((p shr 5 and 63) * 255 / 63).toByte()).put(((p and 31) * 255 / 31).toByte()).put(-1)
        }
    }

    companion object {
        fun createBitmap(width: Int, height: Int, config: Config) = Bitmap(width, height)
    }
}
