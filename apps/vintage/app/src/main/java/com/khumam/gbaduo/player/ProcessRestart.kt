package com.khumam.gbaduo.player

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Process

/**
 * Starts the app's process again and reopens [target] in it. Used when a game needs another console's native library
 * than the one this process already loaded (see NativeLibs): [RestartActivity] runs in its own small process, which
 * outlives this one long enough to open the game again.
 */
object ProcessRestart {
    const val EXTRA_TARGET = "com.khumam.gbaduo.RESTART_TARGET"

    fun relaunch(activity: Activity, target: Intent) {
        val next = Intent(target).setClass(activity, activity.javaClass)
        activity.startActivity(Intent(activity, RestartActivity::class.java)
            .putExtra(EXTRA_TARGET, next)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        activity.finish()
        Process.killProcess(Process.myPid())
    }
}

/** Declared with android:process=":restart". Opens the game in a new app process, then ends its own. */
class RestartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        val target = intent.getParcelableExtra<Intent>(ProcessRestart.EXTRA_TARGET)
        target?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        finish()
        Process.killProcess(Process.myPid())
    }
}
