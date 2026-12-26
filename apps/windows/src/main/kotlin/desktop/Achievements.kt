package desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khumam.gbaduo.achievements.AchievementPopupStyle
import com.khumam.gbaduo.achievements.HardcoreMode
import com.khumam.gbaduo.achievements.RetroAchievements
import com.khumam.gbaduo.achievements.SetCompleteSound
import com.khumam.gbaduo.achievements.UnlockSound
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What RetroAchievements says while a game runs, one card at a time. */
class AchievementPopups : RetroAchievements.GameListener {
    class Card(val title: String, val text: String, val picture: String?)

    var card by mutableStateOf<Card?>(null)
        private set
    /** The measured progress or live challenges, in the corner. */
    var progress by mutableStateOf<Card?>(null)
        private set
    private val waiting = ArrayDeque<Queued>()
    private var until = 0L

    /** The big one, for a whole set. */
    var complete by mutableStateOf<RetroAchievements.SetCompletion?>(null)
        private set

    private class Queued(val card: Card?, val complete: RetroAchievements.SetCompletion? = null, val sound: () -> Unit)

    private fun show(next: Card, sound: () -> Unit = {}) { waiting += Queued(next, sound = sound); tick() }

    /** A click or any button puts the big one away; false when there is none. */
    fun close(): Boolean {
        if (complete == null) return false
        until = 0
        tick()
        return true
    }

    /** For the settings: how a popup looks and sounds now. */
    fun sample() {
        until = 0
        waiting.clear()
        show(Card("Sample achievement · 10", "This is how an unlocked achievement looks.", null)) { UnlockSound.playForUnlock(AppFiles.context) }
    }

    /** The same for a whole set. */
    fun sampleSet() {
        until = 0
        waiting.clear()
        onSetCompleted(RetroAchievements.SetCompletion(false, "Test game", null, null, 48, 805, false))
    }

    fun tick() {
        val now = System.nanoTime()
        if (now < until) return
        val next = waiting.removeFirstOrNull()
        card = next?.card
        complete = next?.complete
        next?.sound?.invoke()
        until = if (next == null) 0 else now + if (next.complete != null) 8_000_000_000 else 5_000_000_000
    }

    override fun onGameLoaded(title: String?, total: Int, unlocked: Int, imageUrl: String?, error: String?) = when {
        error == RetroAchievements.ERROR_UNKNOWN_GAME -> Unit
        error != null -> show(Card("RetroAchievements", error, null))
        total > 0 -> show(Card(title.orEmpty(), "$unlocked of $total achievements" + if (HardcoreMode.enabled(AppFiles.context)) ", hardcore" else "", imageUrl))
        else -> Unit
    }

    override fun onEvent(type: Int, title: String?, description: String?, points: Int, badgeUrl: String?) = when (type) {
        RetroAchievements.EVENT_ACHIEVEMENT -> show(Card("$title · $points", description.orEmpty(), badgeUrl)) { UnlockSound.playForUnlock(AppFiles.context) }
        RetroAchievements.EVENT_DISCONNECTED -> show(Card("RetroAchievements", "Offline. Achievements are kept and sent when it's back.", null))
        RetroAchievements.EVENT_RECONNECTED -> show(Card("RetroAchievements", "Back online.", null))
        RetroAchievements.EVENT_SERVER_ERROR -> show(Card("RetroAchievements", description ?: title ?: "The server had a problem.", null))
        else -> Unit
    }

    override fun onIndicator(type: Int, id: Int, title: String?, progress: String?, badgeUrl: String?) {
        when (type) {
            RetroAchievements.INDICATOR_CHALLENGE_SHOW -> this.progress = Card(title.orEmpty(), "Challenge", badgeUrl)
            RetroAchievements.INDICATOR_PROGRESS_SHOW -> this.progress = Card(title.orEmpty(), progress.orEmpty(), badgeUrl)
            else -> this.progress = null
        }
    }

    override fun onSetCompleted(done: RetroAchievements.SetCompletion) {
        waiting += Queued(null, done) { SetCompleteSound.playForSetComplete(AppFiles.context) }
        tick()
    }
}

@Composable
fun AchievementCard(card: AchievementPopups.Card, modifier: Modifier = Modifier, small: Boolean = false) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density * AchievementPopupStyle.size(AppFiles.context).scale, density.fontScale)) { CardContent(card, modifier, small) }
}

@Composable
private fun CardContent(card: AchievementPopups.Card, modifier: Modifier, small: Boolean) {
    Row(modifier.widthIn(max = if (small) 240.dp else 420.dp).background(Color(Look.theme.lavender).copy(alpha = AchievementPopupStyle.opacity(AppFiles.context) / 100f)).border(3.dp, Color(Look.theme.ink)).padding(if (small) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        var picture by remember(card) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(card) { picture = card.picture?.let { withContext(Dispatchers.IO) { Badges.load(it) } } }
        picture?.let {
            Image(it, null, Modifier.size(if (small) 28.dp else 52.dp).border(2.dp, Color(Look.theme.ink)))
            Spacer(Modifier.width(12.dp))
        }
        Column {
            Label(card.title, size = if (small) 11.sp else 14.sp, bold = true, maxLines = 2)
            Label(card.text, size = if (small) 11.sp else 12.sp, color = Look.theme.inkSoft, maxLines = 3)
        }
    }
}

internal object Badges {
    private val kept = ConcurrentHashMap<String, ImageBitmap>()

    fun load(url: String): ImageBitmap? = kept[url] ?: runCatching {
        val connection = URI(url).toURL().openConnection().apply { connectTimeout = 10_000; readTimeout = 10_000; setRequestProperty("User-Agent", "Vintage-Duo-Plus") }
        org.jetbrains.skia.Image.makeFromEncoded(connection.getInputStream().use { it.readBytes() }).toComposeImageBitmap()
    }.getOrNull()?.also { kept[url] = it }
}

/** Signing in to RetroAchievements; [done] once it worked. */
fun signInPage(open: (MenuPage?) -> Unit, back: () -> Unit, done: () -> Unit): MenuPage {
    val name = MenuField("User name", RetroAchievements.storedUsername.orEmpty())
    val password = MenuField("Password", secret = true)
    return MenuPage("RetroAchievements", listOf("Sign in" to {
        open(MenuPage("RetroAchievements", listOf("Cancel" to back), back = back, text = "Signing in…"))
        var listener: ((RetroAchievements.State) -> Unit)? = null
        var started = false
        listener = { state ->
            when (state) {
                is RetroAchievements.State.LoggingIn -> started = true
                is RetroAchievements.State.LoggedIn -> { listener?.let(RetroAchievements::removeStateListener); android.widget.Toast.show("Signed in as ${state.displayName}"); done() }
                is RetroAchievements.State.Failed -> if (started) {
                    listener?.let(RetroAchievements::removeStateListener)
                    open(MenuPage("RetroAchievements", listOf("Try again" to { open(signInPage(open, back, done)) }, "Back" to back), back = back, text = state.message.ifBlank { "Couldn't reach retroachievements.org. Check your connection." }))
                }
                else -> Unit
            }
        }
        RetroAchievements.login(name.value, password.value)
        password.value = ""
        RetroAchievements.addStateListener(listener)
    }, "Cancel" to back), back = back, fields = listOf(name, password),
        text = "Sign in with your retroachievements.org account. Your password is sent only to them and isn't kept.")
}
