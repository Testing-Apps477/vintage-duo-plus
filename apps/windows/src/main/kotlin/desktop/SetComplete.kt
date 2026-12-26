package desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khumam.gbaduo.achievements.AchievementPopupStyle
import com.khumam.gbaduo.achievements.RetroAchievements
import java.text.DateFormat
import java.util.Date
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Every achievement of a set earned, as the phone app celebrates it (SetCompleteCelebration.kt, AchievementPopups.kt): the
 * window dims, gold rays (purple for a subset) turn behind a big card and pixel sparkles burst out. [played]: for how
 * long the game was, in milliseconds. A click closes it.
 */
@Composable
fun SetComplete(done: RetroAchievements.SetCompletion, played: Long, modifier: Modifier = Modifier, close: () -> Unit) {
    val shown = remember(done) { Animatable(0f) }
    val size = remember(done) { Animatable(0.85f) }
    var time by remember(done) { mutableStateOf(0f) }
    LaunchedEffect(done) {
        launch { shown.animateTo(1f, tween(260)) }
        launch { size.animateTo(1f, tween(320, easing = Overshoot)) }
        val start = withFrameNanos { it }
        while (true) withFrameNanos { time = (it - start) / 1e9f }
    }
    val accent = Color(if (done.subset) Look.theme.purpleLight else Look.theme.yellow)
    BoxWithConstraints(modifier.fillMaxSize().graphicsLayer { alpha = shown.value }.clickable(remember { MutableInteractionSource() }, null, onClick = close), Alignment.Center) {
        val scale = AchievementPopupStyle.size(AppFiles.context).scale * (minOf(maxWidth, maxHeight) / 720.dp).coerceIn(1f, 2.5f)
        Rays(accent, scale) { time }
        SetCard(done, played, scale, minOf(400.dp * scale, maxWidth - 24.dp), Modifier.shrinkToFit(maxHeight - 16.dp).graphicsLayer { scaleX = size.value; scaleY = size.value })
    }
}

/** Android's OvershootInterpolator(1.6). */
private val Overshoot = Easing { t -> (t - 1).let { it * it * (2.6f * it + 1.6f) + 1 } }

private class Spark(val angle: Double, val reach: Float, val size: Dp, val color: Color, val delay: Float, val cross: Boolean)

@Composable
private fun Rays(accent: Color, scale: Float, time: () -> Float) {
    val theme = Look.theme
    val sparks = remember(theme) {
        val random = Random(7)
        val colors = listOf(theme.yellow, theme.yellow, theme.pink, theme.mint, 0xFFFFFFFF.toInt())
        List(48) { i -> Spark(random.nextDouble() * 2 * PI, 0.45f + random.nextFloat() * 0.55f, if (i % 3 == 0) 4.dp else 6.dp, Color(colors[i % colors.size]), random.nextFloat(), i % 7 == 0) }
    }
    Canvas(Modifier.fillMaxSize()) {
        val now = time()
        drawRect(Color(0x8C0A0619))
        val radius = max(size.width, size.height) * 0.75f
        // 20 wedges, a full turn every 40 seconds.
        val wedge = 2 * PI / 20
        val rays = Path()
        for (i in 0 until 20) {
            val a = now / 40 * 2 * PI + i * wedge
            rays.moveTo(center.x, center.y)
            rays.lineTo(center.x + (cos(a) * radius).toFloat(), center.y + (sin(a) * radius).toFloat())
            rays.lineTo(center.x + (cos(a + wedge * 0.4) * radius).toFloat(), center.y + (sin(a + wedge * 0.4) * radius).toFloat())
            rays.close()
        }
        drawPath(rays, Brush.radialGradient(0f to accent.copy(alpha = 0.25f), 0.45f to accent.copy(alpha = 0.11f), 1f to Color.Transparent, center = center, radius = radius))

        // Each sparkle flies out over 0.8 s, then drifts down and fades; they come back in waves.
        val spread = max(size.width, size.height) * 0.55f
        for (spark in sparks) {
            val t = (now - spark.delay * 0.6f) % 3f
            if (t < 0) continue
            val out = 1 - (1 - minOf(t / 0.8f, 1f)).let { it * it }
            val x = center.x + (cos(spark.angle) * spark.reach * spread * out * 1.15).toFloat()
            val y = center.y + (sin(spark.angle) * spark.reach * spread * out * 0.75).toFloat() + max(0f, t - 0.8f) * 18.dp.toPx() * scale
            val color = spark.color.copy(alpha = if (t < 2) 1f else (3 - t).coerceIn(0f, 1f))
            val side = spark.size.toPx() * scale
            fun box(width: Float, height: Float) = drawRect(color, Offset(x - width / 2, y - height / 2), Size(width, height))
            if (spark.cross) { box(side / 1.5f, side * 3.2f); box(side * 3.2f, side / 1.5f) } else box(side, side)
        }
    }
}

@Composable
private fun SetCard(done: RetroAchievements.SetCompletion, played: Long, scale: Float, width: Dp, modifier: Modifier) {
    val theme = Look.theme
    val rim = Color(if (done.subset) theme.purpleLight else theme.yellow)
    val ink = Color(theme.ink)
    fun d(value: Float) = (value * scale).dp
    fun s(value: Float) = (value * scale).sp
    Column(
        modifier.width(width).background(ink).border(d(3f), Color(if (done.subset) theme.yellow else theme.pink)).padding(d(6f)).border(d(4f), rim)
            .padding(horizontal = d(16f), vertical = d(12f)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val count = done.achievements
        Label(if (done.subset) "★ Subset ★" else if (count == 1) "★ 1 earned ★" else "★ All $count earned ★", size = s(10f), display = true, bold = true, color = if (done.subset) theme.yellow else theme.pink)
        Label(if (done.subset) "Subset completed" else if (done.hardcore) "Set mastered" else "Set completed", Modifier.padding(top = d(2f)), size = s(21f), display = true, bold = true,
            color = if (done.subset) theme.onInk else theme.yellow, align = TextAlign.Center)
        var picture by remember(done) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(done) { picture = withContext(Dispatchers.IO) { done.imageUrl?.let(Badges::load) ?: mark } }
        Box(Modifier.padding(top = d(12f), bottom = d(10f)).size(d(if (done.subset) 106f else 122f)).background(Color(theme.purpleDark))
            .border(d(3f), Color(if (done.subset) theme.purple else theme.yellowSoft)).padding(d(5f)).border(d(4f), rim).padding(d(8f)), Alignment.Center) {
            picture?.let { Image(it, null, Modifier.fillMaxSize()) }
        }
        Label(done.gameTitle, size = s(18f), bold = true, color = theme.onInk, align = TextAlign.Center, maxLines = 2)
        Label(if (done.subset) "[${done.setTitle.orEmpty()}]" else "Every achievement in the main set", size = s(12f), bold = done.subset,
            color = if (done.subset) theme.yellow else theme.onInkSoft, align = TextAlign.Center, maxLines = 2)
        Row(Modifier.padding(top = d(14f)).fillMaxWidth(), Arrangement.spacedBy(d(8f))) {
            for ((value, name) in listOf("$count/$count" to "achievements", "${done.points}" to "points", PlayTime.text(played) to "played")) {
                Column(Modifier.weight(1f).background(Color(theme.purpleDark)).border(d(2f), Color(theme.purple)).padding(d(4f), d(7f)), horizontalAlignment = Alignment.CenterHorizontally) {
                    Label(value, size = s(15f), display = true, bold = true, color = theme.yellow, maxLines = 1)
                    Label(name, size = s(10.5f), color = theme.onInkSoft, maxLines = 1)
                }
            }
        }
        Box(Modifier.padding(d(4f), d(12f), d(4f), d(8f)).fillMaxWidth().height(d(12f)).background(Color(theme.mint)).border(d(2f), Color(theme.onInkSoft)))
        Row(Modifier.padding(horizontal = d(4f)).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val who = (RetroAchievements.state as? RetroAchievements.State.LoggedIn)?.displayName
            Label(listOfNotNull(who, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date())).joinToString(" · "), Modifier.weight(1f), size = s(11f), color = theme.onInkSoft, maxLines = 1)
            Label(if (done.hardcore) "Hardcore" else "Softcore", Modifier.background(Color(if (done.hardcore) theme.coral else theme.mint)).padding(d(7f), d(2f)), size = s(9f), display = true, bold = true, maxLines = 1)
        }
    }
}

/** All of it smaller where there is less than its height, as on a small window. */
private fun Modifier.shrinkToFit(room: Dp) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    val fit = (room.toPx() / placeable.height).coerceIn(0.4f, 1f)
    val height = (placeable.height * fit).toInt()
    layout(placeable.width, height) { placeable.placeWithLayer(0, (height - placeable.height) / 2) { scaleX = fit; scaleY = fit } }
}

/** RetroAchievements' own mark, where there is no picture. */
internal val mark by lazy {
    RetroAchievements::class.java.getResourceAsStream("/retroachievements_mark.webp")?.use { org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap() }
}

/** How long each game was played here, all its sessions together. */
object PlayTime {
    private val prefs = AppFiles.context.getSharedPreferences("play_time", android.content.Context.MODE_PRIVATE)

    fun of(game: Game): Long = prefs.getLong("%08x".format(game.crc32), 0)
    fun add(game: Game, millis: Long) = prefs.edit().putLong("%08x".format(game.crc32), of(game) + millis).apply()

    /** As the phone app writes it: "42m", "3h 05m", "120h". */
    fun text(millis: Long): String {
        val minutes = millis / 60_000
        val hours = minutes / 60
        return if (hours == 0L) "${minutes}m" else if (hours >= 100) "${hours}h" else "${hours}h ${"%02d".format(minutes % 60)}m"
    }
}
