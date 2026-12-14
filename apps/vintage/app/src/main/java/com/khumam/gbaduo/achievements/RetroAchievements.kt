package com.khumam.gbaduo.achievements

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.khumam.gbaduo.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * RetroAchievements for GBADuo, built on rcheevos (achievements.c).
 *
 * - Login: username + password once; only the token the server returns is stored.
 *   Nothing touches the network unless you're logged in.
 * - Playing: [gameStarted] / [frame] / [paused] / [gameStopped] are called by EmuThread on
 *   the emu thread. While a game runs, server responses are queued and handed to rcheevos
 *   on that thread before the next frame, because processing them reads emulated memory.
 * - Softcore only for now (see achievements.c).
 *
 * The `@JvmStatic` callbacks below are called from native code; their names and
 * signatures must match achievements.c.
 */
object RetroAchievements {
    private const val TAG = "GBADuoRA"
    private const val TIMEOUT_MS = 30_000

    // Event types from achievements.c.
    const val EVENT_ACHIEVEMENT = 1
    const val EVENT_GAME_COMPLETED = 2
    const val EVENT_SERVER_ERROR = 3
    const val EVENT_DISCONNECTED = 4
    const val EVENT_RECONNECTED = 5

    // Corner indicator types from achievements.c (rcheevos' challenge and progress indicators).
    const val INDICATOR_CHALLENGE_SHOW = 1
    const val INDICATOR_CHALLENGE_HIDE = 2
    const val INDICATOR_PROGRESS_SHOW = 3
    const val INDICATOR_PROGRESS_HIDE = 4

    sealed class State {
        object LoggedOut : State()
        object LoggingIn : State()
        data class LoggedIn(val username: String, val displayName: String, val score: Int) : State()
        data class Failed(val message: String) : State()
    }

    /** What happened in the running game, for on-screen popups. Delivered on the main thread. */
    interface GameListener {
        fun onGameLoaded(title: String?, total: Int, unlocked: Int, imageUrl: String?, error: String?)
        fun onEvent(type: Int, title: String?, description: String?, points: Int, badgeUrl: String?)

        /**
         * A challenge became live or stopped being live, or measured progress went up or should be
         * hidden. [id] is the achievement's id (0 for a progress hide); [progress] is "3/8" or "45%".
         */
        fun onIndicator(type: Int, id: Int, title: String?, progress: String?, badgeUrl: String?) {}

        /** Every achievement of the main set ([subset] false) or of one subset was earned. */
        fun onSetCompleted(done: SetCompletion) {}
    }

    /** A finished set, for the big popup: the game, the set's own name and picture, and its totals. */
    data class SetCompletion(
        val subset: Boolean,
        val gameTitle: String,
        val setTitle: String?,
        val imageUrl: String?,
        val achievements: Int,
        val points: Int,
        val hardcore: Boolean,
    )

    @Volatile var state: State = State.LoggedOut
        private set

    private val main = Handler(Looper.getMainLooper())
    private val http: ExecutorService = Executors.newFixedThreadPool(2) { r -> Thread(r, "gbaduo-ra-http") }
    private val stateListeners = CopyOnWriteArrayList<(State) -> Unit>()
    private val gameListeners = CopyOnWriteArrayList<GameListener>()

    private var credentials: AchievementCredentials? = null
    private val nativeLock = Any()
    private val commands = ConcurrentLinkedQueue<() -> Unit>()
    private var loadRequested = false
    @Volatile private var gameSummary = "No achievements loaded for this ROM."
    private var userAgent = "GBADuo/${BuildConfig.VERSION_NAME}"
    private var initialized = false

    /** True while a game session owns rc_client: responses then wait for the emu thread. */
    @Volatile private var gameActive = false

    /** rc_client has this session's game (its achievements) loaded: progress can be restored into it now. */
    @Volatile private var gameReady = false

    /**
     * Progress from a state loaded before the game's achievements had come from the server (Auto load runs as the game
     * starts): put back once they have, so a run carries on across sessions as if the game never closed.
     */
    @Volatile private var pendingProgress: ByteArray? = null
    private val pendingResponses = ConcurrentLinkedQueue<Triple<Long, ByteArray?, Int>>()
    private var lastIdleAt = 0L

    /** Safe to call often (every screen's onCreate). Logs back in with a stored token. */
    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        credentials = AchievementCredentials(context.applicationContext)
        // Never take a screen down with it: without the native library (e.g. JVM tests),
        // achievements just stay off.
        val ok = runCatching { RaNative.init() }.onFailure { Log.e(TAG, "rc_client unavailable", it) }.getOrDefault(false)
        if (!ok) {
            Log.e(TAG, "rc_client init failed")
            return
        }
        initialized = true
        // <product>/<version> (<system>) <extensions>, as RetroAchievements asks.
        userAgent = "GBA-Duo-Plus/${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE}; ${Build.MODEL}) " +
            RaNative.userAgentClause()
        val stored = credentials?.load()
        val user = stored?.first
        val token = stored?.second
        if (user != null && token != null) {
            setState(State.LoggingIn)
            RaNative.loginWithToken(user, token)
        }
    }

    val storedUsername: String? get() = credentials?.load()?.first
    val isLoggedIn: Boolean get() = state is State.LoggedIn

    fun login(username: String, password: String) {
        if (!initialized) return
        setState(State.LoggingIn)
        nativeCommand { RaNative.loginWithPassword(username.trim(), password) }
    }

    fun logout() {
        if (!initialized) return
        nativeCommand { RaNative.logout(); loadRequested = false }
        credentials?.clear()
        setState(State.LoggedOut)
    }

    fun addStateListener(listener: (State) -> Unit) { stateListeners += listener; listener(state) }
    fun removeStateListener(listener: (State) -> Unit) { stateListeners -= listener }
    fun addGameListener(listener: GameListener) { gameListeners += listener }
    fun removeGameListener(listener: GameListener) { gameListeners -= listener }

    // ---- emu thread -----------------------------------------------------------------

    /** After the core has loaded the ROM. Starts a session only if you're logged in. */
    fun gameStarted() {
        if (!initialized) return
        val s = state
        synchronized(nativeLock) {
            gameActive = true
            gameReady = false
            dropPendingProgress()
            loadRequested = s is State.LoggedIn || s is State.LoggingIn
            if (loadRequested) RaNative.loadGame()
        }
    }

    /** After every emulated frame. */
    fun frame() {
        if (!gameActive) return
        synchronized(nativeLock) { deliverPending(); applyPendingProgress(); RaNative.doFrame() }
    }

    /** While the game is paused; idles about once a second. */
    fun paused() {
        if (!gameActive) return
        synchronized(nativeLock) {
            deliverPending()
            applyPendingProgress()
            val now = System.currentTimeMillis()
            if (now - lastIdleAt >= 1000) {
                lastIdleAt = now
                RaNative.idle()
            }
        }
    }

    /** Before the core unloads. */
    fun gameStopped() {
        if (!gameActive) return
        synchronized(nativeLock) {
            RaNative.unloadGame()
            gameActive = false
            gameReady = false
            dropPendingProgress()
            loadRequested = false
            deliverPending()
            commands.clear()
        }
    }

    private fun deliverPending() {
        while (true) {
            val (handle, body, status) = pendingResponses.poll() ?: break
            RaNative.serverResponse(handle, body, status)
            body?.fill(0)
        }
    }

    private fun nativeCommand(command: () -> Unit) = synchronized(nativeLock) {
        if (gameActive) commands.add(command) else command()
    }
    /** Called between frames, including while a game menu is open. */
    fun serviceCommands() = synchronized(nativeLock) {
        while (true) (commands.poll() ?: break).invoke()
    }
    fun saveProgress(path: String) {
        if (!initialized) return
        val file = java.io.File("$path.ra")
        // Still waiting to be put back: that is this session's progress so far.
        val data = pendingProgress?.copyOf() ?: RaNative.saveProgress()
        if (data == null) {
            file.delete() // an older one would be loaded with this state otherwise
            return
        }
        try { runCatching { file.writeBytes(data) } } finally { data.fill(0) }
    }
    /** After the game was restarted: achievement progress starts over too, as on a fresh boot. */
    fun gameReset() {
        if (!initialized) return
        dropPendingProgress()
        RaNative.loadProgress(null)
    }
    fun loadProgress(path: String) {
        if (!initialized) return
        val data = runCatching { java.io.File("$path.ra").takeIf { it.length() in 1..4_194_304 }?.readBytes() }.getOrNull()
        dropPendingProgress()
        if (data != null && gameActive && !gameReady) {
            pendingProgress = data // the achievements aren't loaded yet: put back once they are
            return
        }
        try { RaNative.loadProgress(data) } finally { data?.fill(0) }
    }

    private fun applyPendingProgress() {
        if (!gameReady) return
        val data = pendingProgress ?: return
        pendingProgress = null
        try { RaNative.loadProgress(data) } finally { data.fill(0) }
    }

    private fun dropPendingProgress() {
        pendingProgress?.fill(0)
        pendingProgress = null
    }

    fun show(activity: android.app.Activity, onDismiss: () -> Unit) {
        if (!isLoggedIn) {
            android.app.AlertDialog.Builder(activity).setTitle("RetroAchievements")
                .setMessage("Sign in from Settings > RetroAchievements.")
                .setPositiveButton("Settings") { _, _ ->
                    onDismiss()
                    activity.startActivity(android.content.Intent(activity, com.khumam.gbaduo.settings.RetroAchievementsActivity::class.java))
                }.setNegativeButton("Close") { _, _ -> onDismiss() }
                .setOnCancelListener { onDismiss() }.show()
            return
        }
        nativeCommand {
            val sets = runCatching { AchievementSets.parse(RaNative.achievementList().toString(Charsets.UTF_8)) }.getOrNull()
            main.post {
                if (activity.isFinishing || activity.isDestroyed) { onDismiss(); return@post }
                AchievementListDialog(activity, sets, gameSummary).apply { setOnDismissListener { onDismiss() } }.show()
            }
        }
    }

    // ---- called from achievements.c ---------------------------------------------

    @JvmStatic
    fun serverCall(handle: Long, url: String, postData: String?, contentType: String?) {
        http.execute {
            var body: ByteArray? = null
            var status = -2 // Retryable transport error; rcheevos handles reconnect/retry.
            var connection: HttpURLConnection? = null
            runCatching {
                val address = URL(url)
                require(address.protocol == "https" && address.host in listOf("retroachievements.org", "www.retroachievements.org"))
                require(address.port in listOf(-1, 443) && address.userInfo == null)
                val active = address.openConnection() as HttpURLConnection
                connection = active
                active.instanceFollowRedirects = false
                active.connectTimeout = TIMEOUT_MS
                active.readTimeout = TIMEOUT_MS
                active.setRequestProperty("User-Agent", userAgent)
                if (postData != null) {
                    active.requestMethod = "POST"
                    active.doOutput = true
                    active.setRequestProperty("Content-Type", contentType ?: "application/x-www-form-urlencoded")
                    val bytes = postData.toByteArray()
                    try { active.outputStream.use { it.write(bytes) } } finally { bytes.fill(0) }
                }
                status = active.responseCode
                body = (if (status >= 400) active.errorStream else active.inputStream)?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (output.size() <= 8 * 1024 * 1024) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                    require(output.size() <= 8 * 1024 * 1024)
                    output.toByteArray()
                }
            }.onFailure { status = -2 /* No request, token or response content enters logs. */ }
            connection?.disconnect()
            synchronized(nativeLock) {
                if (gameActive) pendingResponses += Triple(handle, body, status)
                else { RaNative.serverResponse(handle, body, status); body?.fill(0) }
            }
        }
    }

    @JvmStatic
    fun onLogin(result: Int, error: String?, username: String?, displayName: String?, token: String?, score: Int) {
        if (result == 0 && username != null && token != null) {
            runCatching { credentials?.save(username, token) }
            setState(State.LoggedIn(username, displayName ?: username, score))
            if (gameActive && !loadRequested) nativeCommand {
                if (!loadRequested) { loadRequested = true; RaNative.loadGame() }
            }
        } else {
            // A rejected token means it expired or was revoked: ask for the password again.
            if (result == -34 || result == -35) credentials?.clear()
            setState(State.Failed(error ?: "Login failed"))
        }
    }

    /** rcheevos' result when the ROM's hash isn't in the RetroAchievements database. */
    private const val RC_NO_GAME_LOADED = -29
    const val ERROR_UNKNOWN_GAME = "unknown_game"

    @JvmStatic
    fun onGameLoad(result: Int, error: String?, title: String?, gameId: Int, total: Int, unlocked: Int, imageUrl: String?) {
        if (result == 0) gameReady = true // pending progress is put back before the next frame is checked
        else dropPendingProgress()
        main.post {
            gameSummary = if (total > 0) "$title: $unlocked / $total unlocked" else "No achievements found for this ROM."
            gameListeners.forEach { it.onGameLoaded(title, total, unlocked, imageUrl, when (result) {
                0 -> null
                RC_NO_GAME_LOADED -> ERROR_UNKNOWN_GAME
                else -> error ?: "Unknown error"
            }) }
        }
    }

    @JvmStatic
    fun onEvent(type: Int, title: String?, description: String?, points: Int, badgeUrl: String?) {
        main.post { gameListeners.forEach { it.onEvent(type, title, description, points, badgeUrl) } }
    }

    @JvmStatic
    fun onSetCompleted(subset: Boolean, gameTitle: String?, setTitle: String?, imageUrl: String?, achievements: Int, points: Int, hardcore: Boolean) {
        val done = SetCompletion(subset, gameTitle.orEmpty(), setTitle, imageUrl, achievements, points, hardcore)
        main.post { gameListeners.forEach { it.onSetCompleted(done) } }
    }

    @JvmStatic
    fun onIndicator(type: Int, id: Int, title: String?, progress: String?, badgeUrl: String?) {
        main.post { gameListeners.forEach { it.onIndicator(type, id, title, progress, badgeUrl) } }
    }

    private fun setState(newState: State) {
        state = newState
        main.post { stateListeners.forEach { it(newState) } }
    }

}
