// The phone's two ways to play a sound, for the achievement sounds (UnlockSound.kt).
package android.media

import android.content.Context
import android.net.Uri
import java.io.IOException
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import javax.sound.sampled.FloatControl
import javax.sound.sampled.LineEvent
import javax.swing.SwingUtilities
import kotlin.math.log10

class AudioAttributes {
    class Builder {
        fun setUsage(usage: Int) = this
        fun setContentType(type: Int) = this
        fun build() = AudioAttributes()
    }

    companion object {
        const val USAGE_GAME = 14
        const val CONTENT_TYPE_SONIFICATION = 4
    }
}

class AudioFormat(val rate: Int) {
    class Builder {
        private var rate = 44_100
        fun setEncoding(encoding: Int) = this
        fun setSampleRate(value: Int) = apply { rate = value }
        fun setChannelMask(mask: Int) = this
        fun build() = AudioFormat(rate)
    }

    companion object {
        const val ENCODING_PCM_16BIT = 2
        const val CHANNEL_OUT_MONO = 4
    }
}

private fun Clip.setGain(gain: Float) {
    if (!isControlSupported(FloatControl.Type.MASTER_GAIN)) return
    val control = getControl(FloatControl.Type.MASTER_GAIN) as FloatControl
    control.value = (20 * log10(gain.coerceAtLeast(0.0001f))).coerceIn(control.minimum, control.maximum)
}

/** 16-bit mono samples, played once. */
class AudioTrack private constructor(private val format: AudioFormat) {
    private val clip: Clip = AudioSystem.getClip()

    fun write(samples: ShortArray, from: Int, count: Int) {
        val bytes = ByteArray(count * 2)
        for (i in 0 until count) {
            bytes[i * 2] = samples[from + i].toByte()
            bytes[i * 2 + 1] = (samples[from + i].toInt() shr 8).toByte()
        }
        clip.open(javax.sound.sampled.AudioFormat(format.rate.toFloat(), 16, 1, true, false), bytes, 0, bytes.size)
    }

    fun setVolume(gain: Float) = clip.setGain(gain)
    fun play() = clip.start()
    fun stop() = clip.stop()
    fun release() = clip.close()

    class Builder {
        private var format = AudioFormat(44_100)
        fun setAudioAttributes(attributes: AudioAttributes) = this
        fun setAudioFormat(value: AudioFormat) = apply { format = value }
        fun setBufferSizeInBytes(size: Int) = this
        fun setTransferMode(mode: Int) = this
        fun build() = AudioTrack(format)
    }

    companion object { const val MODE_STATIC = 0 }
}

/** A sound file of the player's: .wav, .aiff or .au, what Java reads by itself. */
class MediaPlayer {
    private val clip: Clip = AudioSystem.getClip()
    private var prepared: (MediaPlayer) -> Unit = {}
    private var completed: (MediaPlayer) -> Unit = {}

    fun setAudioAttributes(attributes: AudioAttributes) {}

    fun setDataSource(context: Context, uri: Uri) {
        try {
            uri.file.inputStream().buffered().use { file -> AudioSystem.getAudioInputStream(file).use(clip::open) }
        } catch (e: Exception) {
            throw IOException(e)
        }
        clip.addLineListener { if (it.type == LineEvent.Type.STOP) SwingUtilities.invokeLater { completed(this) } }
    }

    fun setVolume(left: Float, right: Float) = clip.setGain(left)
    fun setOnPreparedListener(action: (MediaPlayer) -> Unit) { prepared = action }
    fun setOnCompletionListener(action: (MediaPlayer) -> Unit) { completed = action }
    fun setOnErrorListener(action: (MediaPlayer, Int, Int) -> Boolean) {}
    fun prepareAsync() = SwingUtilities.invokeLater { prepared(this) }
    fun start() = clip.start()
    fun stop() = clip.stop()
    fun release() = clip.close()
}
