package com.khumam.gbaduo.settings

import android.text.method.PasswordTransformationMethod
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RetroAchievementsActivityTest {

    private fun fields(view: View): List<EditText> = when (view) {
        is EditText -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { fields(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun passwordIsMasked() {
        val activity = Robolectric.buildActivity(RetroAchievementsActivity::class.java).setup().get()
        val (username, password) = fields(activity.window.decorView)
        password.setText("secret")
        // Shown as dots, not the text: setSingleLine() must not have replaced the password transformation.
        assertTrue(password.transformationMethod is PasswordTransformationMethod)
        val shown = password.transformationMethod.getTransformation(password.text, password).toString()
        assertEquals("••••••", shown)
        assertTrue(username.transformationMethod !is PasswordTransformationMethod)
    }

    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun unlockSoundCardTogglesAndOffersAFileWithoutAResetUntilOneIsChosen() {
        val activity = Robolectric.buildActivity(RetroAchievementsActivity::class.java).setup().get()
        fun shown(text: String) = texts(activity.window.decorView).filter { it.isShown }.map { it.text.toString() }.any { it == text }
        assertTrue(shown("UNLOCK SOUND"))
        assertTrue(shown("On: plays when you unlock an achievement"))
        assertTrue(shown("Built-in chime. Choose a sound file from your device"))
        assertTrue(!shown("USE BUILT-IN CHIME"))
        val card = texts(activity.window.decorView).first { it.text.toString() == "UNLOCK SOUND" }.parent.parent as View
        card.performClick()
        assertTrue(shown("Off: unlocks are silent"))
        assertTrue(!com.khumam.gbaduo.achievements.UnlockSound.enabled(activity))
    }
}
