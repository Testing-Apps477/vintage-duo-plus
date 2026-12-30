package desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/** The small picture of the game kept beside a save state, in the shape the game had on screen. */
object StatePictures {
    /** The longer side. */
    private const val MOST = 400

    /** [frame] as a .png file; the DS's screens one above the other. [aspect]: width over height of one screen. */
    fun of(frame: Frame, aspect: Float): ByteArray? = runCatching {
        val screens = listOfNotNull(frame.main, frame.bottom)
        val tall = screens.size / aspect
        val width = (if (tall > 1) MOST / tall else MOST.toFloat()).roundToInt().coerceAtLeast(1)
        val height = (width / aspect).roundToInt().coerceAtLeast(1)
        val surface = Surface.makeRasterN32Premul(width, height * screens.size)
        try {
            screens.forEachIndexed { i, screen ->
                surface.canvas.drawImageRect(screen.image, Rect.makeWH(screen.width.toFloat(), screen.height.toFloat()),
                    Rect.makeXYWH(0f, (height * i).toFloat(), width.toFloat(), height.toFloat()), FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true)
            }
            surface.makeImageSnapshot().use { image -> image.encodeToData(EncodedImageFormat.PNG)?.use { it.bytes } }
        } finally { surface.close() }
    }.getOrNull()

    fun read(file: File): ImageBitmap? = runCatching {
        if (!file.isFile) null else org.jetbrains.skia.Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap()
    }.getOrNull()
}

/** What a slot looks like: its picture, or null and [without] says why there is none. */
class SlotPicture(val file: File?, val without: String)

/** Save states to pick, with the picture of the one looked at. [pictures]: one for each row. */
class SavesPage(title: String, rows: List<Pair<String, () -> Unit>>, focus: Int, back: () -> Unit, val pictures: List<SlotPicture>) :
    MenuPage(title, rows, focus, back)

@Composable
fun SlotPictureBox(shown: SlotPicture, modifier: Modifier) {
    // The last one stays until the next is read, so going through the slots doesn't flicker.
    val picture = produceState<Pair<SlotPicture, ImageBitmap?>?>(null, shown) {
        value = shown to withContext(Dispatchers.IO) { shown.file?.let(StatePictures::read) }
    }.value
    Box(modifier.pixelBox(Color(Look.theme.ink), Color(Look.theme.ink), 3.dp).padding(3.dp), Alignment.Center) {
        val image = picture?.second
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else if (picture != null) Label(picture.first.without, Modifier.padding(12.dp), size = 13.sp, color = Look.theme.onInk, align = TextAlign.Center)
    }
}

/** A note over the game with a slot's picture above it. */
@Composable
fun SlotNote(text: String, picture: SlotPicture, modifier: Modifier) = Column(modifier.background(Color(Look.theme.ink)).padding(10.dp)) {
    SlotPictureBox(picture, Modifier.size(224.dp, 168.dp))
    Label(text, Modifier.padding(start = 4.dp, top = 8.dp), size = 13.sp, color = Look.theme.onInk)
}
