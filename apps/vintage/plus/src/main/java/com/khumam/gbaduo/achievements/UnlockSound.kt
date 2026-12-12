package com.khumam.gbaduo.achievements

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * A sound the player can turn off, swap for a file of their own and set a volume for: a built-in sound
 * synthesized here (original, so nothing copyrighted ships in the app) or a picked file played for at
 * most [maxCustomMillis] so a long track can't drown the game. [UnlockSound] and [SetCompleteSound].
 */
abstract class PickedSound(
    private val keyEnabled: String,
    private val keyUri: String,
    private val keyName: String,
    private val keyVolume: String,
    val maxCustomMillis: Long,
) {
    /** Volume choices in percent of the game's audio volume; the device volume still applies on top. */
    val VOLUMES = listOf(10, 25, 50, 75, 100)
    open val defaultVolume = 75

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var builtIn: ShortArray? = null
    private var player: MediaPlayer? = null

    /** The built-in sound, mono 16-bit at [SAMPLE_RATE]. */
    protected abstract fun builtInSamples(sampleRate: Int): ShortArray

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(keyEnabled, true)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(keyEnabled, on).apply()
    }

    fun volume(context: Context): Int = prefs(context).getInt(keyVolume, defaultVolume).coerceIn(1, 100)

    fun setVolume(context: Context, percent: Int) {
        prefs(context).edit().putInt(keyVolume, percent.coerceIn(1, 100)).apply()
    }

    /** The picked sound file, or null for the built-in sound. */
    fun customUri(context: Context): Uri? = prefs(context).getString(keyUri, null)?.let(Uri::parse)

    /** The picked file's name as the picker gave it, for the settings summary. */
    fun customName(context: Context): String? = prefs(context).getString(keyName, null)

    fun setCustom(context: Context, uri: Uri?, name: String?) {
        prefs(context).edit().apply {
            if (uri == null) remove(keyUri).remove(keyName)
            else putString(keyUri, uri.toString()).putString(keyName, name)
        }.apply()
    }

    /** Plays the sound if it is on. */
    fun playIfOn(context: Context) {
        if (enabled(context)) play(context)
    }

    /** Plays the chosen sound now, whether or not it is on (the settings preview). */
    fun play(context: Context) {
        val app = context.applicationContext
        val uri = customUri(app)
        val gain = volume(app) / 100f
        if (uri == null || !playFile(app, uri, gain)) playBuiltIn(gain)
    }
    private fun attributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /** False when the file can't even be opened (moved, deleted, permission gone). */
    private fun playFile(context: Context, uri: Uri, gain: Float): Boolean {
        stopFile()
        val mp = MediaPlayer()
        return try {
            mp.setAudioAttributes(attributes())
            mp.setDataSource(context, uri)
            mp.setVolume(gain, gain)
            mp.setOnPreparedListener {
                it.start()
                main.postDelayed({ if (player === it) stopFile() }, maxCustomMillis)
            }
            mp.setOnCompletionListener { if (player === it) stopFile() }
            mp.setOnErrorListener { failed, _, _ ->
                if (player === failed) stopFile()
                playBuiltIn(gain)
                true
            }
            player = mp
            mp.prepareAsync()
            true
        } catch (_: Exception) {
            if (player === mp) player = null
            runCatching { mp.release() }
            false
        }
    }

    private fun stopFile() {
        val mp = player ?: return
        player = null
        runCatching { mp.stop() }
        runCatching { mp.release() }
    }

    private fun playBuiltIn(gain: Float) {
        val samples = builtIn ?: builtInSamples(SAMPLE_RATE).also { builtIn = it }
        runCatching {
            val track = AudioTrack.Builder()
                .setAudioAttributes(attributes())
                .setAudioFormat(AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build())
                .setBufferSizeInBytes(samples.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(samples, 0, samples.size)
            track.setVolume(gain)
            track.play()
            val millis = samples.size * 1000L / SAMPLE_RATE
            main.postDelayed({ runCatching { track.stop() }; track.release() }, millis + 250)
        }
    }

    companion object {
        const val PREFS = "retroachievements"
        const val SAMPLE_RATE = 44_100
    }
}

/**
 * Settings > RetroAchievements > Unlock sound: a short sound as an achievement popup appears.
 * On by default with a built-in chime, at 75% of the game's volume.
 */
object UnlockSound : PickedSound("unlock_sound", "unlock_sound_uri", "unlock_sound_name", "unlock_sound_volume", 6_000L) {
    const val SAMPLE_RATE = PickedSound.SAMPLE_RATE
    const val MAX_CUSTOM_MILLIS = 6_000L
    const val DEFAULT_VOLUME = 75

    /** Plays the unlock sound if it is on. */
    fun playForUnlock(context: Context) = playIfOn(context)

    override fun builtInSamples(sampleRate: Int) = chimeSamples(sampleRate)

    /**
     * The built-in chime: a quick rising three-note arpeggio (A5, E6, A6) of soft bell tones,
     * about 0.9 s with a smooth tail, peaking just under full scale so the volume setting has room.
     */
    fun chimeSamples(sampleRate: Int): ShortArray {
        val notes = listOf(0.00 to 880.0, 0.08 to 1318.51, 0.16 to 1760.0)
        val length = (sampleRate * 0.9).toInt()
        val mix = DoubleArray(length)
        for ((start, freq) in notes) {
            val from = (start * sampleRate).toInt()
            for (i in from until length) {
                val t = (i - from).toDouble() / sampleRate
                val attack = min(1.0, t / 0.004)
                val decay = exp(-t * 5.5)
                // Fundamental plus a quiet octave and a faint inharmonic partial: a small bell.
                val tone = sin(2 * PI * freq * t) +
                    0.35 * sin(2 * PI * freq * 2 * t) * exp(-t * 9) +
                    0.12 * sin(2 * PI * freq * 2.76 * t) * exp(-t * 14)
                mix[i] += tone * attack * decay
            }
        }
        // Fade the last 60 ms to silence so the tail never clicks.
        val fade = (sampleRate * 0.06).toInt()
        for (i in length - fade until length) mix[i] *= (length - i).toDouble() / fade
        val peak = mix.maxOf { abs(it) }.takeIf { it > 0 } ?: 1.0
        val gain = 0.95 * Short.MAX_VALUE / peak
        return ShortArray(length) { (mix[it] * gain).toInt().toShort() }
    }
}
