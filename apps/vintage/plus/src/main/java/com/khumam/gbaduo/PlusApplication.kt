package com.khumam.gbaduo

import android.app.Activity
import android.os.Bundle
import android.view.ViewTreeObserver
import com.khumam.gbaduo.player.singlescreen.SingleScreenWindows

/** Keeps the official second-screen clock lifecycle (GbaDuoApp); SS also opts into immersive phone windows. */
class PlusApplication : GbaDuoApp() {
    override fun onCreate() {
        super.onCreate()
        PlusUpgrade.migrate(this)
        com.khumam.gbaduo.emu.Console.restore(this)
        if (!BuildConfig.SINGLE_SCREEN) return
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private val listeners = HashMap<Activity, ViewTreeObserver.OnWindowFocusChangeListener>()
            override fun onActivityPostCreated(activity: Activity, state: Bundle?) {
                listeners[activity] = SingleScreenWindows.attach(activity)
            }
            override fun onActivityPostResumed(activity: Activity) = SingleScreenWindows.hideBars(activity)
            override fun onActivityDestroyed(activity: Activity) {
                listeners.remove(activity)?.let { activity.window.decorView.viewTreeObserver.removeOnWindowFocusChangeListener(it) }
            }
            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
        })
    }
}
