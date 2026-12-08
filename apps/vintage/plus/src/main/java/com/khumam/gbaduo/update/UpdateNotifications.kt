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
 * release and asks whether to download it. Settings > About turns these notifications on or off. Asked at most
 * once every [QUIET_HOURS] hours, so the library opening again (after a game, or another console's restart)
 * doesn't ask again.
 */
object UpdateNotifications {
    private const val PREFS = "update_notifications"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LAST_ASKED = "last_asked"
    private const val QUIET_HOURS = 12L

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, on).apply()
    }

    /** From the library's onCreate: checks in the background and shows the popup if there is an update. */
    fun checkOnLaunch(activity: Activity) {
        if (!ForkUpdates.enabled || !enabled(activity)) return
        val now = System.currentTimeMillis()
        val last = prefs(activity).getLong(KEY_LAST_ASKED, 0L)
        if (now - last in 0 until QUIET_HOURS * 60 * 60 * 1000) return
        val app = activity.applicationContext
        Executors.newSingleThreadExecutor().also { io ->
            io.execute {
                val result = ForkUpdates.check(UrlHttp())
                io.shutdown()
                if (result !is UpdateCheck.Available) return@execute
                Handler(Looper.getMainLooper()).post {
                    if (activity.isFinishing || activity.isDestroyed || !enabled(app)) return@post
                    prefs(app).edit().putLong(KEY_LAST_ASKED, System.currentTimeMillis()).apply()
                    show(activity, result.release)
                }
            }
        }
    }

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
