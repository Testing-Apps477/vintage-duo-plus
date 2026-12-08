package com.khumam.gbaduo.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.khumam.gbaduo.R
import com.khumam.gbaduo.library.artwork.UrlHttp
import com.khumam.gbaduo.player.PixelMenuDialog
import com.khumam.gbaduo.settings.AboutActivity
import java.util.concurrent.Executors

/**
 * The update popup: when the library opens, a build with an update channel (see [ForkUpdates]) looks for a newer
 * release and asks whether to download it. Settings > About turns these notifications on or off. The same build is
 * asked about at most once every [QUIET_HOURS] hours, so the library opening again (after a game, or another
 * console's restart) doesn't ask again; a newer build than the one last asked about is asked about at once.
 */
object UpdateNotifications {
    private const val PREFS = "update_notifications"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LAST_ASKED = "last_asked"
    private const val KEY_LAST_BUILD = "last_asked_build"
    private const val QUIET_HOURS = 12L

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, on).apply()
    }

    /** Process-wide: when the last check started, so the library coming back to the front checks at most this often. */
    @Volatile private var lastCheckAt = 0L
    private const val CHECK_EVERY_MS = 10L * 60 * 1000

    /**
     * From the library's onResume (a cold start, or coming back to the app): checks in the background, at most every
     * few minutes, and shows the popup if there is an update.
     */
    fun checkOnLaunch(activity: Activity) {
        if (!ForkUpdates.enabled || !enabled(activity)) return
        val started = android.os.SystemClock.elapsedRealtime()
        if (lastCheckAt != 0L && started - lastCheckAt < CHECK_EVERY_MS) return
        lastCheckAt = started
        val app = activity.applicationContext
        Executors.newSingleThreadExecutor().also { io ->
            io.execute {
                val result = ForkUpdates.check(UrlHttp())
                io.shutdown()
                if (result !is UpdateCheck.Available) return@execute
                val build = result.release.version.toIntOrNull() ?: 0
                Handler(Looper.getMainLooper()).post {
                    if (activity.isFinishing || activity.isDestroyed || !enabled(app)) return@post
                    if (!shouldAsk(prefs(app).getInt(KEY_LAST_BUILD, 0), prefs(app).getLong(KEY_LAST_ASKED, 0L), build, System.currentTimeMillis())) return@post
                    prefs(app).edit().putLong(KEY_LAST_ASKED, System.currentTimeMillis()).putInt(KEY_LAST_BUILD, build).apply()
                    show(activity, result.release)
                }
            }
        }
    }

    /** Asks about [build] unless it is the build last asked about, fewer than [QUIET_HOURS] hours ago. */
    fun shouldAsk(lastBuild: Int, lastAskedAt: Long, build: Int, now: Long): Boolean =
        build > lastBuild || now - lastAskedAt !in 0 until QUIET_HOURS * 60 * 60 * 1000

    private fun show(activity: Activity, release: AppRelease) {
        val rows = listOf<Pair<String, () -> Unit>>(
            activity.getString(R.string.update_popup_download) to {
                activity.startActivity(Intent(activity, AboutActivity::class.java).putExtra(AboutActivity.EXTRA_DOWNLOAD, true))
            },
            activity.getString(R.string.update_popup_later) to {},
            activity.getString(R.string.update_popup_stop) to {
                setEnabled(activity, false)
                Toast.makeText(activity, R.string.update_popup_stopped, Toast.LENGTH_LONG).show()
            },
        )
        val title = activity.getString(R.string.update_popup_title) + " (build ${release.version})"
        PixelMenuDialog(activity, title, rows).show()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
