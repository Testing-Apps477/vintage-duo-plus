package desktop

import android.content.Context
import java.io.File
import kotlin.concurrent.thread

/**
 * Windows' Auto HDR for this program. On a screen in HDR mode Windows gives it by itself to the programs it knows as
 * games, such as RetroArch, and shows any other at the plain SDR brightness: the same colors look brighter and flatter.
 * Windows reads both of its settings when a program starts to draw, so a change counts from the next start.
 */
object AutoHdr {
    /** The installed program; null when run from the sources, where it would be a setting for all of Java. */
    private val program = System.getProperty("jpackage.app-path")?.takeIf { WholeScreen.ready }
    private val prefs get() = AppFiles.context.getSharedPreferences("auto_hdr", Context.MODE_PRIVATE)

    val available get() = program != null

    /** As Windows has it, so its own Settings > Display > Graphics and this program's say the same. */
    val on get() = program?.let { state(read(CHOICES, it)) } ?: prefs.getBoolean("on", true)

    /** Windows' own switch for every program: without it the one for this program does nothing. */
    val allowed get() = state(read(CHOICES, "DirectXUserGlobalSettings")) != false

    fun set(on: Boolean) {
        val program = program ?: return
        prefs.edit().putBoolean("on", on).apply()
        write(CHOICES, program, with(read(CHOICES, program), on))
        force(program, on)
    }

    /**
     * Before the first window. A choice made in Windows' settings stays. Should the first start with it end in a crash, the
     * next one is without it: returns what to tell the player then.
     */
    fun prepare(): String? {
        val program = program ?: return null
        // The process that tried it first, if it neither lasted nor closed. The library's may still be at it when a game starts.
        val crashed = prefs.getString("trying", null)?.toLongOrNull()?.let { !ProcessHandle.of(it).isPresent } == true
        if (crashed) { tried(); set(false) }
        else if (state(read(CHOICES, program)) == null) set(prefs.getBoolean("on", true))
        else force(program, on)
        if (on && allowed && !prefs.getBoolean("works", false)) {
            prefs.edit().putString("trying", ProcessHandle.current().pid().toString()).commit()
            // Closing the program isn't a crash.
            Runtime.getRuntime().addShutdownHook(Thread { tried() })
            thread(isDaemon = true, name = "auto-hdr") {
                Thread.sleep(8_000)
                prefs.edit().putBoolean("works", true).commit()
                tried()
            }
        }
        return if (crashed) "The app closed by itself with Auto HDR, so that is off now. It is in Settings, Picture." else null
    }

    private fun tried() { prefs.edit().remove("trying").commit() }

    /** Windows offers Auto HDR only to what it knows as a game; this is its way to have it for another program. */
    private fun force(program: String, on: Boolean) {
        write(OWN, "Name", if (on) File(program).name else null)
        write(OWN, "D3DBehaviors", if (on) "BufferUpgradeOverride=1" else null)
    }

    private const val CHOICES = "Software\\Microsoft\\DirectX\\UserGpuPreferences"
    private const val OWN = "Software\\Microsoft\\Direct3D\\VintageDuoPlus"

    /** "AutoHDREnable=2097;GpuPreference=2;": the last bit says whether it is on. Null when there is no such choice. */
    internal fun state(choices: String?): Boolean? = choices?.split(';')?.firstOrNull { it.startsWith("AutoHDREnable=") }
        ?.substringAfter('=')?.toIntOrNull()?.let { it and 1 == 1 }

    /** [choices] with Auto HDR [on] or off, and the others as they were. */
    internal fun with(choices: String?, on: Boolean): String =
        (choices.orEmpty().split(';').filter { it.isNotEmpty() && !it.startsWith("AutoHDREnable=") } + "AutoHDREnable=${if (on) 2097 else 2096}").joinToString(";", postfix = ";")

    private fun read(key: String, name: String): String? = if (WholeScreen.ready) runCatching { get(key, name) }.getOrNull() else null
    private fun write(key: String, name: String, value: String?) { if (WholeScreen.ready) runCatching { put(key, name, value) } }

    /** pc.c: a text of this user's part of the registry; null when it isn't there. */
    private external fun get(key: String, name: String): String?
    /** pc.c: a null [value] takes it away. */
    private external fun put(key: String, name: String, value: String?): Boolean
}
