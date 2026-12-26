package android.os

import javax.swing.SwingUtilities
import javax.swing.Timer

object Looper { fun getMainLooper() = this }

class Handler(looper: Looper) {
    fun post(action: () -> Unit) = SwingUtilities.invokeLater(action)
    fun postDelayed(action: () -> Unit, millis: Long) = Timer(millis.toInt()) { action() }.apply { isRepeats = false; start() }
}
