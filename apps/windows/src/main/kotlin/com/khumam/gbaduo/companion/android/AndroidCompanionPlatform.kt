package com.khumam.gbaduo.companion.android

import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.khumam.gbaduo.companion.LayoutParser
import com.khumam.gbaduo.companion.style.CssParser
import com.khumam.gbaduo.companion.style.FontFace
import com.khumam.gbaduo.companion.ui.CompanionPlatform
import com.khumam.gbaduo.emu.NativeCore
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MaskFilter

/**
 * The desktop side of the companion UI, under the name CompanionController looks for: pack fonts and images (every path
 * checked to stay inside the pack), `gfx:` sprites from the pack's Lua script, and blurred box shadows. UI thread only.
 */
class AndroidCompanionPlatform(private val packDir: File, private val fontFaces: List<FontFace>) : CompanionPlatform {

    private val families = HashMap<List<String>, FontFamily>()
    private val bitmaps = HashMap<File, ImageBitmap?>()
    private var spritePixels = 0
    private val sprites = LinkedHashMap<String, ImageBitmap>(64, 0.75f, true)

    override fun fontFamily(families: List<String>): FontFamily = this.families.getOrPut(families) {
        families.firstNotNullOfOrNull { resolveFamily(it) } ?: FontFamily.Default
    }

    private fun resolveFamily(family: String): FontFamily? {
        if (family.startsWith(LayoutParser.ASSET_FONT_PREFIX)) {
            val file = packFile("assets/" + family.removePrefix(LayoutParser.ASSET_FONT_PREFIX)) ?: return null
            return FontFamily(Font(file))
        }
        val faces = fontFaces.filter { it.family.equals(family, ignoreCase = true) && it.file.isFile }
        if (faces.isNotEmpty()) {
            return FontFamily(faces.map {
                Font(it.file, FontWeight(it.weight.coerceIn(1, 1000)), if (it.italic) FontStyle.Italic else FontStyle.Normal)
            })
        }
        return when (family.lowercase()) {
            "serif" -> FontFamily.Serif
            "sans-serif", "system-ui", "ui-sans-serif" -> FontFamily.SansSerif
            "monospace", "ui-monospace" -> FontFamily.Monospace
            "cursive" -> FontFamily.Cursive
            else -> null
        }
    }

    override fun cssImage(url: String, baseDir: File?): ImageBitmap? = packFile(url, baseDir)?.let { bitmap(it) }

    /** An `asset:` path (relative to the pack's `assets/`) or a `gfx:` sprite key; null if not available (yet). */
    fun loadImage(key: String): ImageBitmap? = when {
        key.startsWith("asset:") -> packFile("assets/" + key.removePrefix("asset:"))?.let { bitmap(it) }
        key.startsWith("gfx:") -> sprite(key)
        else -> null
    }

    override fun setBlur(paint: Paint, radius: Float) {
        // Android's shadow layer blurs by about half its radius.
        paint.asFrameworkPaint().maskFilter = if (radius > 0f) MaskFilter.makeBlur(FilterBlurMode.NORMAL, radius / 2f) else null
    }

    private fun packFile(relativePath: String, baseDir: File? = null): File? =
        CssParser.resolveUrl(relativePath, baseDir ?: packDir, packDir)?.takeIf { it.isFile }

    private fun bitmap(file: File): ImageBitmap? = bitmaps.getOrPut(file) {
        runCatching { Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap() }
            .onFailure { Log.w(TAG, "Bad image $file", it) }.getOrNull()
    }

    private fun sprite(key: String): ImageBitmap? {
        sprites[key]?.let { return it }
        val data = NativeCore.nativeImage(key) ?: return null
        val width = data[0]
        val height = data[1]
        if (width <= 0 || height <= 0 || data.size < 2 + width * height) return null
        val bytes = ByteBuffer.allocate(width * height * 4).order(ByteOrder.LITTLE_ENDIAN)
        bytes.asIntBuffer().put(data, 2, width * height)
        val bitmap = Bitmap()
        bitmap.installPixels(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), bytes.array(), width * 4)
        bitmap.setImmutable()
        val image = bitmap.asComposeImageBitmap()
        sprites[key] = image
        spritePixels += width * height
        val oldest = sprites.entries.iterator()
        while (spritePixels > SPRITE_CACHE_PIXELS && sprites.size > 1) {
            val dropped = oldest.next().value
            spritePixels -= dropped.width * dropped.height
            oldest.remove()
        }
        return image
    }

    private companion object {
        const val TAG = "CompanionPlatform"

        /** script.c's IMAGE_CACHE_MAX_PIXELS. */
        const val SPRITE_CACHE_PIXELS = 4 * 1024 * 1024
    }
}
