package com.khumam.gbaduo.achievements

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import com.khumam.gbaduo.settings.RetroAchievementsActivity

/** The running game's achievements over the game, or the way to sign in. */
fun RetroAchievements.show(activity: Activity, onDismiss: () -> Unit) {
    if (!isLoggedIn) {
        AlertDialog.Builder(activity).setTitle("RetroAchievements")
            .setMessage("Sign in from Settings > RetroAchievements.")
            .setPositiveButton("Settings") { _, _ ->
                onDismiss()
                activity.startActivity(Intent(activity, RetroAchievementsActivity::class.java))
            }.setNegativeButton("Close") { _, _ -> onDismiss() }
            .setOnCancelListener { onDismiss() }.show()
        return
    }
    achievements { sets, summary ->
        if (activity.isFinishing || activity.isDestroyed) onDismiss()
        else AchievementListDialog(activity, sets, summary).apply { setOnDismissListener { onDismiss() } }.show()
    }
}
