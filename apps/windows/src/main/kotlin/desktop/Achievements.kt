package desktop

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.khumam.gbaduo.achievements.HardcoreMode
import com.khumam.gbaduo.achievements.RetroAchievements
import com.khumam.gbaduo.achievements.SetCompleteSound
import com.khumam.gbaduo.achievements.UnlockSound
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/** What RetroAchievements says while a game runs, one card at a time (the phone app's AchievementPopups.kt). */
class AchievementPopups : RetroAchievements.GameListener {
    /** [picture]: null for none, empty for RetroAchievements' own mark. */
    class Card(val label: String, val title: String, val text: String? = null, val points: Int = 0, val picture: String? = null, val millis: Long = 3_500)
    /** An achievement being worked towards ("3/8"), or a challenge that is on. */
    class Indicator(val title: String, val progress: String, val picture: String?)

    var card by mutableStateOf<Card?>(null)
        private set
    /** The big one, for a whole set. */
    var complete by mutableStateOf<RetroAchievements.SetCompletion?>(null)
        private set
    var progress by mutableStateOf<Indicator?>(null)
        private set
    private var progressUntil = 0L
    /** Newest first. */
    val challenges = mutableStateListOf<Pair<Int, Indicator>>()

    private val waiting = ArrayDeque<Queued>()
    private var until = 0L
    private var announced: String? = null

    private class Queued(val card: Card?, val complete: RetroAchievements.SetCompletion? = null, val sound: () -> Unit)

    private fun show(next: Card, sound: () -> Unit = {}) { waiting += Queued(next, sound = sound); tick() }
    private fun say(title: String, text: String? = null, millis: Long = 3_500, picture: String? = null) = show(Card("RetroAchievements", title, text, picture = picture, millis = millis))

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
        show(Card("Achievement unlocked", "Test achievement", "This is how an unlock looks in game.", 10, "", 5_000)) { UnlockSound.playForUnlock(AppFiles.context) }
    }

    /** The same for a whole set. */
    fun sampleSet() {
        until = 0
        waiting.clear()
        onSetCompleted(RetroAchievements.SetCompletion(false, "Test game", null, null, 48, 805, false))
    }

    fun tick() {
        val now = System.nanoTime()
        if (progress != null && now > progressUntil) progress = null
        if (now < until) return
        val next = waiting.removeFirstOrNull()
        card = next?.card
        complete = next?.complete
        next?.sound?.invoke()
        until = if (next == null) 0 else now + (next.card?.let { it.millis + 2 * FADE } ?: 8_000) * 1_000_000
    }

    fun onState(state: RetroAchievements.State) {
        if (state !is RetroAchievements.State.LoggedIn || state.username == announced) return
        announced = state.username
        say("Signed in", state.displayName, 2_800)
    }

    override fun onGameLoaded(title: String?, total: Int, unlocked: Int, imageUrl: String?, error: String?) {
        // rcheevos says again what is live.
        progress = null
        challenges.clear()
        when {
            error == RetroAchievements.ERROR_UNKNOWN_GAME ->
                say("This ROM isn't recognized, so achievements are off. ROM hacks and uncommon dumps usually aren't supported.", millis = 5_000)
            error != null -> say(error)
            total == 0 -> say(title.orEmpty(), "No achievements for this game", picture = imageUrl)
            else -> say(title.orEmpty(), "$unlocked of $total achievements unlocked" + if (HardcoreMode.enabled(AppFiles.context)) ", hardcore" else "", picture = imageUrl)
        }
    }

    override fun onEvent(type: Int, title: String?, description: String?, points: Int, badgeUrl: String?) = when (type) {
        RetroAchievements.EVENT_ACHIEVEMENT ->
            show(Card("Achievement unlocked", title.orEmpty(), description, points, badgeUrl, 5_000)) { UnlockSound.playForUnlock(AppFiles.context) }
        RetroAchievements.EVENT_DISCONNECTED -> say("Offline, unlocks will be sent later")
        RetroAchievements.EVENT_RECONNECTED -> say("Back online", millis = 2_500)
        RetroAchievements.EVENT_SERVER_ERROR -> say(description ?: title ?: "The server had a problem.")
        else -> Unit
    }

    override fun onIndicator(type: Int, id: Int, title: String?, progress: String?, badgeUrl: String?) {
        val indicator = Indicator(title.orEmpty(), progress.orEmpty(), badgeUrl)
        when (type) {
            // The end normally comes two seconds later; in case it never does, tick() ends it.
            RetroAchievements.INDICATOR_PROGRESS_SHOW -> { this.progress = indicator; progressUntil = System.nanoTime() + 4_000_000_000 }
            RetroAchievements.INDICATOR_PROGRESS_HIDE -> this.progress = null
            RetroAchievements.INDICATOR_CHALLENGE_SHOW -> if (challenges.none { it.first == id }) challenges.add(0, id to indicator)
            RetroAchievements.INDICATOR_CHALLENGE_HIDE -> challenges.removeAll { it.first == id }
        }
    }

    override fun onSetCompleted(done: RetroAchievements.SetCompletion) {
        waiting += Queued(null, done) { SetCompleteSound.playForSetComplete(AppFiles.context) }
        tick()
    }

    companion object {
        /** Coming and going, in milliseconds. */
        const val FADE = 220L
    }
}

/** The achievements' pictures. */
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
