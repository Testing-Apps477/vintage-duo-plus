// The phone's two ways to play a sound, for the achievement sounds (UnlockSound.kt).
package android.media

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import javax.sound.sampled.FloatControl
import javax.sound.sampled.LineEvent
import javax.sound.sampled.UnsupportedAudioFileException
import javax.swing.SwingUtilities
import javazoom.jl.decoder.Bitstream
import javazoom.jl.decoder.Decoder
import javazoom.jl.decoder.SampleBuffer
import kotlin.concurrent.thread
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

/** A sound file of the player's: .mp3, and what Java reads by itself (.wav, .aiff, .au). */
class MediaPlayer {
    private val clip: Clip = AudioSystem.getClip()
    private var file: File? = null
    private var gain = 1f
    private var released = false
    private var prepared: (MediaPlayer) -> Unit = {}
    private var completed: (MediaPlayer) -> Unit = {}
    private var failed: (MediaPlayer, Int, Int) -> Boolean = { _, _, _ -> false }

    fun setAudioAttributes(attributes: AudioAttributes) {}

    fun setDataSource(context: Context, uri: Uri) {
        if (!uri.file.canRead()) throw IOException("${uri.file} can't be read")
        file = uri.file
    }

    fun setVolume(left: Float, right: Float) { gain = left }
    fun setOnPreparedListener(action: (MediaPlayer) -> Unit) { prepared = action }
    fun setOnCompletionListener(action: (MediaPlayer) -> Unit) { completed = action }
    fun setOnErrorListener(action: (MediaPlayer, Int, Int) -> Boolean) { failed = action }

    /** Reading an .mp3 takes a moment, so not on the window's own thread. */
    fun prepareAsync() {
        thread(name = "sound file", isDaemon = true) {
            val sound = runCatching { SoundFile.read(file!!) }
            SwingUtilities.invokeLater {
                if (released) return@invokeLater
                sound.mapCatching { clip.open(it.format, it.samples, 0, it.samples.size) }.onSuccess {
                    clip.setGain(gain)
                    clip.addLineListener { if (it.type == LineEvent.Type.STOP) SwingUtilities.invokeLater { completed(this) } }
                    prepared(this)
                }.onFailure { failed(this, 0, 0) }
            }
        }
    }

    fun start() = clip.start()
    fun stop() = clip.stop()
    fun release() { released = true; clip.close() }
}

/** The start of a sound file, as the samples to play. */
class SoundFile(val format: javax.sound.sampled.AudioFormat, val samples: ByteArray) {
    companion object {
        /** Longer than any achievement sound plays (PickedSound.maxCustomMillis), so a whole song isn't read for one. */
        private const val SECONDS = 15

        fun plays(file: File) = runCatching { read(file) }.isSuccess

        fun read(file: File): SoundFile = try {
            file.inputStream().buffered().use { AudioSystem.getAudioInputStream(it).use { sound ->
                val frame = sound.format.frameSize.coerceAtLeast(1)
                SoundFile(sound.format, sound.readNBytes((sound.format.frameRate * SECONDS).toInt() * frame))
            } }
        } catch (_: UnsupportedAudioFileException) {
            mp3(file)
        }

        private fun mp3(file: File): SoundFile = file.inputStream().buffered().use { input ->
            val stream = Bitstream(input)
            val decoder = Decoder()
            val out = ByteArrayOutputStream()
            var rate = 0
            var channels = 0
            var millis = 0f
            while (millis < SECONDS * 1000) {
                val header = stream.readFrame() ?: break
                val part = decoder.decodeFrame(header, stream) as SampleBuffer
                if (rate == 0) { rate = part.sampleFrequency; channels = part.channelCount }
                for (i in 0 until part.bufferLength) { val it = part.buffer[i].toInt(); out.write(it); out.write(it shr 8) }
                millis += header.ms_per_frame()
                stream.closeFrame()
            }
            // Something else can have a few bytes that look like a frame.
            if (millis < 50) throw IOException("$file isn't a sound this can read")
            SoundFile(javax.sound.sampled.AudioFormat(rate.toFloat(), 16, channels, true, false), out.toByteArray())
        }
    }
}
