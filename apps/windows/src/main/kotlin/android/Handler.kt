package android.os

import javax.swing.SwingUtilities

object Looper { fun getMainLooper() = this }

class Handler(looper: Looper) {
    fun post(action: () -> Unit) = SwingUtilities.invokeLater(action)
}
