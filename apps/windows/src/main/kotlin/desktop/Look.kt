package desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khumam.gbaduo.library.ui.Pixel

/** The phone app's look: graph paper, thick ink outlines and flat colours, in the picked theme. */
object Look {
    val theme get() = Pixel.theme
    val display = FontFamily(Font("silkscreen.ttf"), Font("silkscreen_bold.ttf", FontWeight.Bold))
    val body = FontFamily(
        Font("plex_mono.ttf"), Font("plex_mono_medium.ttf", FontWeight.Medium), Font("plex_mono_semibold.ttf", FontWeight.SemiBold))
}

fun Modifier.graphPaper() = drawBehind {
    drawRect(Color(Look.theme.cream))
    if (Pixel.plainBackground) return@drawBehind
    val step = 24.dp.toPx()
    val line = Color(Look.theme.grid)
    var x = 0f
    while (x <= size.width) { drawLine(line, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx()); x += step }
    var y = 0f
    while (y <= size.height) { drawLine(line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()); y += step }
}

/** The phone app's panels and buttons (PixelBoxDrawable): a flat [fill] inside a [border], with a hard [shadow] to the lower right. */
fun Modifier.pixelBox(fill: Color, border: Color, width: Dp, shadow: Dp = 0.dp, shadowColor: Color = Color(Look.theme.ink)) = drawBehind {
    val away = shadow.toPx()
    val face = Size(size.width - away, size.height - away)
    if (away > 0) drawRect(shadowColor, Offset(away, away), face)
    drawRect(fill, size = face)
    val line = width.toPx()
    if (line > 0) drawRect(border, Offset(line / 2, line / 2), Size(face.width - line, face.height - line), style = Stroke(line))
}

@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 14.sp,
    color: Int = Look.theme.ink,
    bold: Boolean = false,
    display: Boolean = false,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = Int.MAX_VALUE,
    spacing: TextUnit = TextUnit.Unspecified,
) = BasicText(
    text, modifier,
    TextStyle(Color(color), size, if (bold) FontWeight.SemiBold.let { if (display) FontWeight.Bold else it } else FontWeight.Normal,
        fontFamily = if (display) Look.display else Look.body, textAlign = align, letterSpacing = spacing, lineHeight = size * 1.3f),
    maxLines = maxLines, overflow = TextOverflow.Ellipsis,
)

@Composable
fun PixelButton(
    text: String,
    modifier: Modifier = Modifier,
    fill: Int = Look.theme.whiteSoft,
    size: TextUnit = 13.sp,
    outline: Dp = 3.dp,
    align: Alignment = Alignment.Center,
    lightUp: Boolean = true,
    /** Room beside the text. */
    side: Dp = 14.dp,
    /** Where the focus can be sent. */
    at: FocusRequester? = null,
    /** Colors the start of the button, where an ON is. */
    mark: Int? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Box(
        modifier.background(Color(if (hovered && lightUp && LastUsed.now == LastUsed.MOUSE) Look.theme.yellow else fill))
            .drawBehind {
                if (mark == null) return@drawBehind
                drawRect(Color(mark), size = Size(42.dp.toPx(), this.size.height))
                drawRect(Color(Look.theme.ink), Offset(42.dp.toPx(), 0f), Size(outline.toPx(), this.size.height))
            }
            .border(outline, Color(Look.theme.ink))
            .pressable(source, at, onClick = onClick).padding(horizontal = side, vertical = 9.dp),
        contentAlignment = align,
    ) { Label(text, size = size, bold = true, maxLines = 1) }
}
