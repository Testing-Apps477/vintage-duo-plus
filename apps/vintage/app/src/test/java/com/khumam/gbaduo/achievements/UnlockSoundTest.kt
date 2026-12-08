package com.khumam.gbaduo.achievements

import android.net.Uri
import org.robolectric.RuntimeEnvironment
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UnlockSoundTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Test fun onByDefaultWithTheBuiltInChime() {
        assertTrue(UnlockSound.enabled(context))
        assertNull(UnlockSound.customUri(context))
    }

    @Test fun toggleAndCustomFileAreRemembered() {
        UnlockSound.setEnabled(context, false)
        assertFalse(UnlockSound.enabled(context))
        val uri = Uri.parse("content://com.android.providers.media.documents/document/audio%3A42")
        UnlockSound.setCustom(context, uri, "unlock.mp3")
        assertEquals(uri, UnlockSound.customUri(context))
        assertEquals("unlock.mp3", UnlockSound.customName(context))
        UnlockSound.setCustom(context, null, null)
        assertNull(UnlockSound.customUri(context))
        assertNull(UnlockSound.customName(context))
    }

    @Test fun volumeDefaultsTo75AndIsRemembered() {
        assertEquals(75, UnlockSound.volume(context))
        UnlockSound.setVolume(context, 25)
        assertEquals(25, UnlockSound.volume(context))
        UnlockSound.setVolume(context, 400)
        assertEquals(100, UnlockSound.volume(context))
    }

    @Test fun chimeIsShortNearFullScaleAndEndsSilent() {
        val rate = UnlockSound.SAMPLE_RATE
        val samples = UnlockSound.chimeSamples(rate)
        assertTrue(samples.size in rate / 2..rate)
        val peak = samples.maxOf { abs(it.toInt()) }
        assertTrue(peak in Short.MAX_VALUE * 9 / 10..Short.MAX_VALUE)
        // Starts and ends at silence, so it never clicks.
        assertEquals(0, samples.first().toInt())
        assertTrue(abs(samples.last().toInt()) < 200)
    }

    @Test fun playingWithoutAFileOrWithAMissingFileNeverThrows() {
        UnlockSound.play(context)
        UnlockSound.setCustom(context, Uri.parse("content://missing.provider/sound.ogg"), "sound.ogg")
        UnlockSound.play(context)
        UnlockSound.setEnabled(context, false)
        UnlockSound.playForUnlock(context)
    }
}
