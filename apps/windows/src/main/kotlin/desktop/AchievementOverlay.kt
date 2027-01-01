package desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.khumam.gbaduo.achievements.AchievementPopupStyle
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * RetroAchievements over the game, as the phone app shows it: the popups at the top centre (AchievementPopups.kt), and
 * progress and live challenges in the bottom right corner (AchievementIndicators.kt). Over a game they move with its pictures,
 * by its [clock].
 */
@Composable
fun AchievementOverlay(popups: AchievementPopups, clock: MonotonicFrameClock? = null) {
    if (popups.card == null && popups.progress == null && popups.challenges.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // A phone's popup is as wide as its game. Here it grows with the window, as the set complete popup does.
        val room = (minOf(maxWidth, maxHeight) / 720.dp).coerceIn(1f, 2.5f) * (maxWidth / 440.dp).coerceIn(0.6f, 1f)
        val scale = AchievementPopupStyle.size(AppFiles.context).scale * room
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
            popups.card?.let { card ->
                key(card) { Popup(card, clock, Modifier.align(Alignment.TopCenter).padding(16.dp).widthIn(max = 420.dp).fillMaxWidth()) }
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(10.dp), Arrangement.spacedBy(8.dp), Alignment.End) {
                popups.progress?.let { Progress(it) }
                if (popups.challenges.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                    for ((id, challenge) in popups.challenges) key(id) { Challenge(challenge, clock) }
                }
            }
        }
    }
}

/** The dark panel with the yellow rim; the player's opacity is for the panel alone. */
private fun Modifier.panel(border: Dp, shadow: Dp) =
    pixelBox(Color(Look.theme.ink).copy(alpha = AchievementPopupStyle.opacity(AppFiles.context) / 100f), Color(Look.theme.yellow), border, shadow)

/** A picture from RetroAchievements, and their mark until it is there. */
@Composable
internal fun rememberBadge(url: String?): ImageBitmap? {
    var picture by remember(url) { mutableStateOf(mark) }
    LaunchedEffect(url) { if (!url.isNullOrBlank()) withContext(Dispatchers.IO) { Badges.load(url) }?.let { picture = it } }
    return picture
}

@Composable
private fun Badge(url: String?, size: Dp, border: Int) =
    Box(Modifier.size(size).pixelBox(Color(Look.theme.purpleDark), Color(border), 2.dp).padding(2.dp)) {
        rememberBadge(url)?.let { Image(it, null, Modifier.fillMaxSize()) }
    }

private val EaseOut = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)

@Composable
private fun Popup(card: AchievementPopups.Card, clock: MonotonicFrameClock?, modifier: Modifier) {
    val theme = Look.theme
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        withContext(clock ?: EmptyCoroutineContext) {
            shown.animateTo(1f, tween(AchievementPopups.FADE.toInt(), easing = EaseOut))
            delay(card.millis)
            shown.animateTo(0f, tween(AchievementPopups.FADE.toInt(), easing = EaseOut))
        }
    }
    Row(modifier.graphicsLayer { alpha = shown.value }.panel(3.dp, 4.dp).padding(start = 12.dp, top = 10.dp, end = 20.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        card.picture?.let {
            Badge(it, 56.dp, theme.onInkSoft)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Label(card.label.uppercase(), size = 11.sp, display = true, bold = true, color = theme.yellow, maxLines = 2, spacing = 0.1.em)
            Label(card.title, size = 15.sp, bold = true, color = theme.onInk, maxLines = if (card.text == null) 4 else 2)
            if (!card.text.isNullOrBlank()) Label(card.text, size = 12.sp, color = theme.onInkSoft, maxLines = 3)
        }
        if (card.points > 0) Label(if (card.points == 1) "1 pt" else "${card.points} pts", Modifier.padding(start = 14.dp).background(Color(theme.yellow)).padding(8.dp, 3.dp),
            size = 11.sp, display = true, bold = true, maxLines = 1)
    }
}

@Composable
private fun Progress(progress: AchievementPopups.Indicator) {
    val theme = Look.theme
    Row(Modifier.panel(2.dp, 3.dp).padding(start = 6.dp, top = 6.dp, end = 13.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge(progress.picture, 34.dp, theme.onInkSoft)
        Column(Modifier.padding(start = 8.dp)) {
            IndicatorName("Progress", progress.title)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(progress.progress, size = 13.sp, bold = true, color = theme.onInk, maxLines = 1)
                fraction(progress.progress)?.let {
                    Box(Modifier.padding(start = 6.dp).size(84.dp, 6.dp).pixelBox(Color(theme.purpleDark), Color.Black, 1.dp)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(it).background(Color(theme.mint)))
                    }
                }
            }
        }
    }
}

/** Its name long enough to read, then only its picture and a blinking dot until the challenge is over. */
@Composable
private fun Challenge(challenge: AchievementPopups.Indicator, clock: MonotonicFrameClock?) {
    val theme = Look.theme
    var named by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(2_500); named = false }
    val blink = remember { Animatable(1f) }
    LaunchedEffect(Unit) { withContext(clock ?: EmptyCoroutineContext) { blink.animateTo(0.15f, infiniteRepeatable(tween(600), RepeatMode.Reverse)) } }
    Row(Modifier.panel(2.dp, 3.dp).padding(start = 3.dp, top = 3.dp, end = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            Badge(challenge.picture, 34.dp, theme.yellow)
            Box(Modifier.align(Alignment.TopEnd).size(9.dp).graphicsLayer { alpha = blink.value }.pixelBox(Color(theme.coral), Color.Black, 2.dp))
        }
        if (named) Column(Modifier.padding(start = 8.dp, end = 7.dp)) { IndicatorName("Challenge on", challenge.title) }
    }
}

@Composable
private fun IndicatorName(label: String, title: String) {
    Label(label.uppercase(), size = 9.sp, display = true, bold = true, color = Look.theme.yellow, maxLines = 1, spacing = 0.1.em)
    Label(title, Modifier.widthIn(max = 150.dp), size = 11.sp, bold = true, color = Look.theme.onInk, maxLines = 1)
}

/** "3/8" and "45%" as a part of 1; null for anything else. */
private fun fraction(progress: String): Float? {
    val text = progress.replace(",", "").trim()
    if (text.endsWith("%")) return text.dropLast(1).trim().toFloatOrNull()?.div(100)?.coerceIn(0f, 1f)
    val (done, total) = text.split("/").takeIf { it.size == 2 }?.map { it.trim().toFloatOrNull() ?: return null } ?: return null
    return if (total > 0) (done / total).coerceIn(0f, 1f) else null
}
